package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordInfoEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.media.hasJoinedAgain
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component

/** Records outlive the contents and courses they were used in: they belong to their creator, who may use them again. */
@Component
class MediaRecordListener(
    private val records: MediaRecordRepository,
    private val progress: MediaRecordProgressRepository,
    private val files: MediaFiles,
    private val embedded: EmbeddedFiles,
    private val notices: MaterialNotices,
    private val courses: CourseApi,
    private val contents: ContentApi,
) {
    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation != CrudOperation.DELETE || event.contentIds.isEmpty()) return
        records.lockAllById(records.findLinksByContentIds(event.contentIds).map { it.mediaRecordId }.toSet()).forEach { it.contentIds.removeAll(event.contentIds.toSet()) }
        progress.forgetContents(event.contentIds)
        embedded.forget(event.contentIds)
    }

    /** Files that a question shows have no other link to it than its text. */
    @ApplicationModuleListener
    fun on(event: AssessmentContentMutatedEvent) = embedded.set(event.assessmentId, event.embeddedMediaRecordIds, event.publishedAt)

    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation != CrudOperation.DELETE) return
        records.lockAllById(records.findIdsByCourseId(event.courseId)).forEach {
            it.courseIds.remove(event.courseId)
            notices.forget(it.id!!, event.courseId)
            if (it.isLost) files.delete(it)
        }
    }

    @ApplicationModuleListener
    fun on(event: MediaRecordInfoEvent) {
        val record = records.lockById(event.mediaRecordId) ?: return
        record.pageCount = event.pageCount
        record.durationSeconds = event.durationSeconds
    }

    /** Records belong to a person and not to a course, so they only change if the whole user is deleted. */
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val courseId = event.courseId
        if (courseId != null) {
            if (courses.hasJoinedAgain(event)) return
            progress.forgetUserInCourse(event.userId, courseId, courses.membershipsOfUser(event.userId).map { it.courseId })
            progress.forgetFinished(event.userId, contents.contentsByCourseId(courseId).map { it.id })
            return
        }
        progress.forgetUser(event.userId)
        progress.forgetFinished(event.userId)
        if (records.lockIdsByCreator(event.userId).isEmpty()) return
        records.handOverUsed(event.userId, DELETED_USER)
        records.findAllByCreatorIdInOrderByCreatedAt(listOf(event.userId)).forEach(files::delete)
    }
}
