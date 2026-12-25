package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.content.REPETITION_ENABLED
import de.unistuttgart.iste.meitrex.content.REPETITION_MAX_INTERVAL
import de.unistuttgart.iste.meitrex.content.STAGES_IN_ORDER
import de.unistuttgart.iste.meitrex.content.persistence.ContentEntity
import de.unistuttgart.iste.meitrex.content.persistence.ContentRepository
import de.unistuttgart.iste.meitrex.content.persistence.ItemRepository
import de.unistuttgart.iste.meitrex.content.persistence.ProgressEntity
import de.unistuttgart.iste.meitrex.content.persistence.ProgressId
import de.unistuttgart.iste.meitrex.content.persistence.ProgressLogEntity
import de.unistuttgart.iste.meitrex.content.persistence.ProgressLogRepository
import de.unistuttgart.iste.meitrex.content.persistence.ProgressRepository
import de.unistuttgart.iste.meitrex.content.persistence.ProgressRow
import de.unistuttgart.iste.meitrex.content.persistence.StageRepository
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ChapterCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.CourseCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ItemResponse
import de.unistuttgart.iste.meitrex.contracts.event.StageCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.generated.dto.CompositeProgressInformation
import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.slf4j.LoggerFactory
import org.springframework.data.repository.findByIdOrNull
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

@Service
@Transactional(readOnly = true)
class ProgressService(
    private val contents: ContentRepository,
    private val stages: StageRepository,
    private val items: ItemRepository,
    private val progress: ProgressRepository,
    private val log: ProgressLogRepository,
    private val courses: CourseApi,
    private val settings: SettingsService,
    private val events: DomainEvents,
    private val jdbc: JdbcTemplate,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    /** Has an entry for each of [courseIds]. The number of queries does not depend on how many there are. */
    fun courseStates(userId: UUID, courseIds: Collection<UUID>): Map<UUID, CourseState> {
        val contentsOf = contents.statesByCourses(userId, courseIds).groupBy { it.courseId }
        val stagesOf = stages.positionsByCourses(courseIds).groupBy { it.courseId }
        val chaptersOf = courseIds.associateWith { id ->
            contentsOf[id].orEmpty().map { it.chapterId }.toSet() + stagesOf[id].orEmpty().map { it.chapterId }
        }
        val closed = closedChapters(userId, chaptersOf)
        return courseIds.associateWith {
            CourseState(contentsOf[it].orEmpty(), stagesOf[it].orEmpty(), settings.get(STAGES_IN_ORDER, it), closed)
        }
    }

    /**
     * Chapters that have not started are closed to students. Tutors, administrators and super users prepare them. The
     * caller has checked that a user without membership may see the course at all.
     */
    private fun closedChapters(userId: UUID, chaptersOf: Map<UUID, Set<UUID>>): Set<UUID> {
        if (chaptersOf.values.all { it.isEmpty() }) return emptySet()
        val attended = courses.membershipsOfUser(userId).filter { it.role == UserRoleInCourse.STUDENT }.map { it.courseId }.toSet()
        val relevant = chaptersOf.filterKeys { it in attended }
        val chapterIds = relevant.values.flatten()
        if (chapterIds.isEmpty()) return emptySet()
        val chapters = try {
            courses.chaptersByIds(chapterIds)
        } catch (_: MeitrexNotFoundException) {
            // a chapter was just deleted, and its contents are about to follow; treat it as closed
            relevant.keys.flatMap { courses.chaptersByCourseId(it) }
        }
        val now = OffsetDateTime.now()
        return chapterIds.toSet() - chapters.filter { !it.startDate.isAfter(now) }.map { it.id }.toSet()
    }

    fun courseState(userId: UUID, courseId: UUID): CourseState = courseStates(userId, listOf(courseId)).getValue(courseId)

    fun studentsWhoMayWorkOn(contentId: UUID, studentIds: Collection<UUID>): Set<UUID> {
        val content = contents.findByIdOrNull(contentId) ?: return emptySet()
        val chapter = courses.chaptersByIds(listOf(content.chapterId)).single()
        val closed = if (chapter.startDate.isAfter(OffsetDateTime.now())) setOf(chapter.id) else emptySet()
        val inChapter = contents.statesByChapter(DELETED_USER, content.chapterId)
        val stagesOfChapter = stages.positionsByChapter(content.chapterId)
        val inOrder = settings.get(STAGES_IN_ORDER, content.courseId)
        val learned = progress.learnedInChapter(content.chapterId, studentIds).groupBy({ it.userId }, { it.contentId })
        return studentIds.filter { student ->
            val own = learned[student].orEmpty()
            CourseState(inChapter.map { it.copy(learned = it.id in own) }, stagesOfChapter, inOrder, closed).isAvailable(contentId)
        }.toSet()
    }

    fun progressOfChapter(chapterId: UUID, userId: UUID): CompositeProgressInformation = contents.statesByChapter(userId, chapterId).progress()

    fun stageStates(userId: UUID, stageIds: Collection<UUID>): Map<UUID, StageState> {
        val positions = stages.positionsByIds(stageIds)
        val states = courseStates(userId, positions.map { it.courseId }.toSet())
        return positions.associate { it.id to states.getValue(it.courseId).stage(it.id) }
    }

    /** Leaves out the log, which [logs] provides. */
    fun userProgress(userId: UUID, contentIds: Collection<UUID>): Map<UUID, UserProgressData> {
        val now = OffsetDateTime.now()
        return contents.progressOf(userId, contentIds).associate { it.contentId to it.toDto(userId, now) }
    }

    /** By content id, the newest entry first. */
    fun logs(userId: UUID, contentIds: Collection<UUID>): Map<UUID, List<ProgressLogItem>> =
        log.findNewestFirst(userId, contentIds).groupBy({ it.contentId }, { it.toDto() })

    /** By user, with logs; only contents the user has worked on. */
    fun inCourse(courseId: UUID, userIds: Collection<UUID>): Map<UUID, List<UserProgressData>> {
        val now = OffsetDateTime.now()
        val logs = log.findInCourseNewestFirst(courseId, userIds).groupBy({ it.userId to it.contentId }, { it.toDto() })
        return progress.findInCourse(courseId, userIds).groupBy({ it.userId }, {
            ProgressRow(it.contentId, courseId, it.initialLearningInterval, it.learningInterval, it.lastLearnedAt)
                .toDto(it.userId, now).copy(log = logs[it.userId to it.contentId].orEmpty())
        })
    }

    private fun ProgressRow.toDto(userId: UUID, now: OffsetDateTime): UserProgressData {
        // a lecturer may switch repetition off for a content after students have learned it
        val interval = initialLearningInterval?.let { learningInterval ?: it }?.takeIf { settings.get(REPETITION_ENABLED, courseId) }
        val next = interval?.let { lastLearnedAt?.plusDays(it.toLong()) }
        return UserProgressData(
            userId = userId,
            contentId = contentId,
            log = emptyList(),
            learningInterval = interval,
            nextLearnDate = next,
            lastLearnDate = lastLearnedAt,
            isLearned = lastLearnedAt != null,
            isDueForReview = next?.isBefore(now) ?: false,
        )
    }

    /** Stores one attempt and tells the other modules about it and about what it completed. */
    @Transactional
    fun record(event: ContentProgressedEvent) {
        val content = contents.findByIdOrNull(event.contentId)
        if (content == null) {
            logger.info("Ignoring progress on content {}, which has been deleted", event.contentId)
            return
        }
        lockProgress(event.userId, content.courseId)
        if (log.existsByEventId(event.eventId)) return

        val now = OffsetDateTime.now()
        val correctness = event.correctness.coerceIn(0.0, 1.0)
        val id = ProgressId(event.userId, event.contentId)
        val current = progress.findByIdOrNull(id) ?: ProgressEntity(id)
        val newlyLearned = event.success && current.lastLearnedAt == null
        val wasDue = isDue(current, content, now)
        current.attempts++
        if (event.success) current.lastLearnedAt = now
        current.learningInterval = (current.learningInterval ?: content.initialLearningInterval)?.let {
            nextLearningInterval(it, event.success, correctness, event.hintsUsed, settings.get(REPETITION_MAX_INTERVAL, content.courseId))
        }
        progress.save(current)
        val entry = log.save(
            ProgressLogEntity(event.eventId, event.userId, event.contentId, now, event.success, correctness, event.hintsUsed, event.timeToComplete),
        )

        if (newlyLearned) publishCompletions(event.userId, content)
        events.publish(
            UserProgressUpdatedEvent(
                sequenceNo = entry.id!!,
                userId = event.userId,
                contentId = event.contentId,
                chapterId = content.chapterId,
                courseId = content.courseId,
                attempt = current.attempts,
                success = event.success,
                correctness = correctness,
                hintsUsed = event.hintsUsed,
                timeToComplete = event.timeToComplete,
                responses = itemResponses(event.responses),
                mediaType = event.mediaType,
                wasDueForReview = wasDue,
            ),
        )
    }

    private fun isDue(current: ProgressEntity, content: ContentEntity, now: OffsetDateTime): Boolean {
        val learned = current.lastLearnedAt ?: return false
        val interval = content.initialLearningInterval?.let { current.learningInterval ?: it } ?: return false
        return settings.get(REPETITION_ENABLED, content.courseId) && !learned.plusDays(interval.toLong()).isAfter(now)
    }

    /**
     * Until commit, no other progress of this user in this course is recorded. So of two contents finished at the same
     * time, the second sees the first and completes the stage; and sequence numbers grow in the order of commits.
     */
    private fun lockProgress(userId: UUID, courseId: UUID) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", { _ -> }, "content.progress $userId $courseId")
    }

    /** [content] was the last one missing if everything is learned now. */
    private fun publishCompletions(userId: UUID, content: ContentEntity) {
        // only what is learned matters here, not what is open
        val state = CourseState(contents.statesByCourses(userId, listOf(content.courseId)), stages = emptyList(), stagesInOrder = true)
        content.stage?.id?.takeIf { content.required && state.stage(it).requiredProgress >= 100.0 && isFirstCompletion(userId, it) }
            ?.let { events.publish(StageCompletedEvent(content.courseId, content.chapterId, it, userId)) }
        if (state.progressOfChapter(content.chapterId).isComplete) {
            events.publish(ChapterCompletedEvent(content.courseId, content.chapterId, userId))
        }
        if (state.progress().isComplete) events.publish(CourseCompletedEvent(content.courseId, userId))
    }

    /** A stage can be completed again after it was given more contents, but that is told only once. */
    private fun isFirstCompletion(userId: UUID, stageId: UUID) = jdbc.update(
        """insert into content.completed_stage (stage_id, user_id) select id, ? from content.stage where id = ? for key share
           on conflict do nothing""",
        userId, stageId,
    ) == 1

    /** Items deleted in the meantime are left out. */
    private fun itemResponses(responses: List<ContentProgressedEvent.Response>): List<ItemResponse> {
        if (responses.isEmpty()) return emptyList()
        val byId = items.findAllById(responses.map { it.itemId }.distinct()).associateBy { it.id }
        return responses.mapNotNull { response ->
            byId[response.itemId]?.let { item ->
                ItemResponse(response.itemId, response.response, item.skills.map { it.id!! }, item.bloomLevels, response.wasDue)
            }
        }
    }
}
