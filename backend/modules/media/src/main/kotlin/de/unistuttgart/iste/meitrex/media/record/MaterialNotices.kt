package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.MediaType
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import jakarta.persistence.EntityNotFoundException
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Tells a course about new material, once for each file: not when it is uploaded, but when a content with it is open. The
 * chapter and the course may start much later, so what is still to be told is written down.
 */
@Component
class MaterialNotices(
    private val jdbc: JdbcClient,
    private val records: MediaRecordRepository,
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val events: DomainEvents,
    private val transaction: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** A content of this course shows the record now. Nothing happens if the course has been told before. */
    fun expect(recordId: UUID, courseId: UUID) {
        jdbc.sql("insert into media.material_notice (media_record_id, course_id, due_at) values (?, ?, ?) on conflict do nothing")
            .params(recordId, courseId, OffsetDateTime.now() + PAUSE).update()
    }

    fun fileArrived(recordId: UUID) {
        jdbc.sql("update media.material_notice set due_at = ? where media_record_id = ? and due_at is not null")
            .params(OffsetDateTime.now() + PAUSE, recordId).update()
    }

    fun forget(recordId: UUID, courseId: UUID) {
        jdbc.sql("delete from media.material_notice where media_record_id = ? and course_id = ?").params(recordId, courseId).update()
    }

    @Scheduled(
        fixedDelayString = "\${meitrex.media.notice-check-interval:PT1M}",
        initialDelayString = "\${meitrex.media.notice-check-interval:PT1M}",
    )
    fun tellDue() {
        val due = jdbc.sql("select course_id, media_record_id from media.material_notice where due_at <= now() order by due_at limit $BATCH")
            .query { row, _ -> row.getObject(1, UUID::class.java) to row.getObject(2, UUID::class.java) }.list()
        for ((courseId, recordIds) in due.groupBy({ it.first }, { it.second })) {
            try {
                val course = courses.courseById(courseId)
                transaction.executeWithoutResult { lockDue(courseId, recordIds).takeIf { it.isNotEmpty() }?.let { tell(course, it) } }
            } catch (_: EntityNotFoundException) {
                recordIds.forEach { forget(it, courseId) } // the course is gone
            } catch (e: RuntimeException) {
                log.warn("Could not tell course {} about new material, will try again: {}", courseId, e.message)
            }
        }
    }

    /** Another replica may be at work on the same. */
    private fun lockDue(courseId: UUID, recordIds: List<UUID>): List<UUID> = jdbc.sql(
        """select media_record_id from media.material_notice where course_id = ? and media_record_id = any(?::uuid[]) and due_at <= now()
           for update skip locked""",
    ).params(courseId, recordIds.joinToString(",", "{", "}")).query { row, _ -> row.getObject(1, UUID::class.java) }.list()

    private fun tell(course: Course, recordIds: List<UUID>) {
        val now = OffsetDateTime.now()
        val later = now + RECHECK
        // it may be published any time, while the start is known
        if (!course.published) return setDue(course.id, recordIds, later)
        if (course.startDate.isAfter(now)) return setDue(course.id, recordIds, minOf(course.startDate, later))
        if (course.endDate.isBefore(now)) return setDue(course.id, recordIds, null)

        val found = records.findAllById(recordIds)
        val inCourse = contents.contentsByIds(found.flatMap { it.contentIds }.distinct()).filter { it.metadata.courseId == course.id }
        val starts = courses.chaptersByIds(inCourse.map { it.metadata.chapterId }.distinct()).associate { it.id to it.startDate }
        val open = mutableMapOf<UUID, MutableList<MediaRecordEntity>>()
        for (record in found) {
            val id = record.id!!
            val content = inCourse.filter { it.id in record.contentIds }.minByOrNull { starts.getValue(it.metadata.chapterId) }
            if (content == null) {
                forget(id, course.id) // taken out of the content again
                continue
            }
            val start = starts.getValue(content.metadata.chapterId)
            when {
                record.file == null -> setDue(course.id, listOf(id), later)
                start.isAfter(now) -> setDue(course.id, listOf(id), minOf(start, later))
                else -> open.getOrPut(content.id) { mutableListOf() } += record
            }
        }
        if (open.isEmpty()) return
        val (students, staff) = courses.membershipsInCourse(course.id).partition { it.role == UserRoleInCourse.STUDENT }
        for (content in inCourse) {
            val new = open[content.id] ?: continue
            // who still has to finish an earlier stage finds the file there; a link to a locked page would be of no use
            val readers = staff.map { it.userId } + contents.studentsWhoMayWorkOn(content.id, students.map { it.userId })
            if (readers.isNotEmpty()) events.publish(notification(course.id, content, new, readers))
            setDue(course.id, new.map { it.id!! }, null)
        }
    }

    private fun notification(courseId: UUID, content: Content, new: List<MediaRecordEntity>, readers: List<UUID>): NotificationEvent {
        val single = new.singleOrNull()
        val selected = single?.let { "?${if (it.type == MediaType.VIDEO) "selectedVideo" else "selectedDocument"}=${it.id}" }.orEmpty()
        return NotificationEvent(
            courseId = courseId,
            userIds = readers,
            serverSource = ServerSource.MEDIA,
            title = "New material: ${single?.name ?: content.metadata.name}",
            link = "/courses/$courseId/media/${content.id}$selected",
            message = if (single == null) new.joinToString { it.name } else "",
        )
    }

    /** With null the row stays, so that nobody hears of the file again. */
    private fun setDue(courseId: UUID, recordIds: List<UUID>, dueAt: OffsetDateTime?) {
        jdbc.sql("update media.material_notice set due_at = cast(:due as timestamptz) where course_id = :course and media_record_id = any(:ids::uuid[])")
            .param("due", dueAt?.toString()).param("course", courseId).param("ids", recordIds.joinToString(",", "{", "}")).update()
    }

    private companion object {
        /** So that files uploaded together are told together, and lecturers have time to put a new content into its stage. */
        val PAUSE: Duration = Duration.ofMinutes(5)

        /** Dates can be moved. */
        val RECHECK: Duration = Duration.ofHours(1)
        const val BATCH = 1000
    }
}
