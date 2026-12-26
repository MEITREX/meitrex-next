package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AskedTutorAQuestionEvent
import de.unistuttgart.iste.meitrex.contracts.event.ChapterCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivity
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivityEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordDeletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordInfoEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordWorkedOnEvent
import de.unistuttgart.iste.meitrex.contracts.event.StageCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.SubmissionCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.TutorCategory
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Turns what happens elsewhere into rewards. Every event counts once, however often it is delivered. Whatever users can
 * repeat at will has a limit here: a script must not be worth more than learning. For the contents of a course only those
 * who do not teach it get something, see [Players.earnsIn]; posts in the forum count for everybody.
 */
@Component
class GamificationListener(
    private val players: Players,
    private val goals: GoalService,
    private val items: ItemService,
    private val leaderboards: LeaderboardService,
    private val features: Features,
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val media: MediaApi,
    private val settings: SettingsService,
    private val jdbc: JdbcClient,
) {
    @ApplicationModuleListener
    fun on(event: UserProgressUpdatedEvent) = forPlayer(event.userId, event.courseId) { player ->
        if (!players.isFirst(player, "progress:${event.contentId}:${event.sequenceNo}", event.courseId)) return@forPlayer
        val type = contents.contentsByIds(listOf(event.contentId)).firstOrNull()?.metadata?.type
        val isFirstSuccess = event.success && players.isFirst(player, "passed:${event.contentId}", event.courseId)
        // after a success the content is not due again before the next day
        val isRepetition = event.success && event.wasDueForReview
        if (players.earnsIn(player, event.courseId)) addXpForResult(player, event, type, isFirstSuccess, isRepetition)
        val overtook = leaderboards.add(event.userId, event.courseId, event.correctness, event.attempt)
        goals.record(player, event.courseId, Activity(GoalType.CONTENT, event.contentId))
        if (type == ContentType.QUIZ) {
            val best = players.improveBest(player, event.contentId, event.courseId, event.correctness)
            goals.record(player, event.courseId, Activity(GoalType.QUIZZES, score = event.correctness, previousBest = best.takeUnless { isRepetition }))
        }
        if (overtook) goals.record(player, event.courseId, Activity(GoalType.RANK_UP))
    }

    private fun addXpForResult(player: PlayerEntity, event: UserProgressUpdatedEvent, type: ContentType?, isFirstSuccess: Boolean, isRepetition: Boolean) {
        when (type) {
            ContentType.QUIZ -> if (isFirstSuccess || isRepetition) players.addXp(player, XpCause.QUIZ_QUESTION, event.courseId, event.responses.size)
            // each card has a date of its own; only those that were new or due count
            ContentType.FLASHCARDS -> if (event.success) {
                val cards = players.takeToday(player, Daily.FLASHCARD, settings.get(SELF_REPORTED_PER_DAY), event.responses.count { it.wasDue })
                players.addXp(player, XpCause.FLASHCARD, event.courseId, cards)
            }
            // both are graded again after every change, correction or push, but passed only once
            ContentType.SUBMISSION -> players.addXp(
                player, XpCause.SUBMISSION, event.courseId,
                times = event.responses.count { it.response >= 0.5 && players.isFirst(player, "task:${it.itemId}", event.courseId) },
            )
            ContentType.ASSIGNMENT, ContentType.UML_EXERCISE -> if (isFirstSuccess) players.addXp(player, XpCause.ASSIGNMENT, event.courseId)
            ContentType.MEDIA, null -> Unit
        }
    }

    /** For something that is completed only once. */
    private fun addXpOnce(player: PlayerEntity, event: String, cause: XpCause, courseId: UUID) {
        if (players.earnsIn(player, courseId) && players.isFirst(player, event, courseId)) players.addXp(player, cause, courseId)
    }

    @ApplicationModuleListener
    fun on(event: StageCompletedEvent) = forPlayer(event.userId, event.courseId) { player ->
        addXpOnce(player, "stage:${event.stageId}", XpCause.STAGE, event.courseId)
        goals.record(player, event.courseId, Activity(GoalType.STAGE, event.stageId))
    }

    @ApplicationModuleListener
    fun on(event: ChapterCompletedEvent) = forPlayer(event.userId, event.courseId) { player ->
        addXpOnce(player, "chapter:${event.chapterId}", XpCause.CHAPTER, event.courseId)
        if (courses.chaptersByCourseId(event.courseId).minByOrNull { it.number }?.id == event.chapterId) {
            goals.record(player, event.courseId, Activity(GoalType.FIRST_CHAPTER))
        }
    }

    @ApplicationModuleListener
    fun on(event: CourseCompletedEvent) = forPlayer(event.userId, event.courseId) { player ->
        addXpOnce(player, "course:${event.courseId}", XpCause.COURSE, event.courseId)
    }

    @ApplicationModuleListener
    fun on(event: ForumActivityEvent) = forPlayer(event.userId, event.courseId) { player ->
        if (!players.isFirst(player, "forum:${event.eventId}", event.courseId)) return@forPlayer
        val kind = when (event.activity) {
            ForumActivity.THREAD, ForumActivity.QUESTION, ForumActivity.INFO -> Daily.POST
            ForumActivity.ANSWER -> Daily.ANSWER
            ForumActivity.ANSWER_ACCEPTED -> Daily.ANSWER_ACCEPTED
        }
        if (!isWithinDay(player, kind)) return@forPlayer
        when (event.activity) {
            ForumActivity.THREAD, ForumActivity.QUESTION, ForumActivity.INFO -> players.addXp(player, XpCause.FORUM_POST, event.courseId)
            ForumActivity.ANSWER_ACCEPTED -> players.addXp(player, XpCause.ANSWER_ACCEPTED, event.courseId)
            ForumActivity.ANSWER -> goals.record(player, event.courseId, Activity(GoalType.FORUM_ANSWERS))
        }
    }

    /** Only questions about the lecture count. What the user asked is not stored. */
    @ApplicationModuleListener
    fun on(event: AskedTutorAQuestionEvent) {
        val courseId = event.courseId ?: return
        if (event.category != TutorCategory.LECTURE) return
        forPlayer(event.userId, courseId) { player ->
            if (players.isFirst(player, "tutor:${event.eventId}", courseId) && isWithinDay(player, Daily.TUTOR_QUESTION)) {
                goals.record(player, courseId, Activity(GoalType.TUTOR_QUESTIONS))
            }
        }
    }

    @ApplicationModuleListener
    fun on(event: SubmissionCompletedEvent) {
        val courseId = coursesOf(listOf(event.submissionId)).singleOrNull() ?: return // deleted in the meantime
        forPlayer(event.userId, courseId) { player ->
            if (!players.earnsIn(player, courseId) || !players.isFirst(player, "submission:${event.submissionId}", courseId)) return@forPlayer
            players.addXp(player, XpCause.SUBMISSION, courseId)
            items.rewardSubmission(player)
        }
    }

    /**
     * A media record can be used in several courses. One the user learns in and that gives experience is enough, but the
     * record counts only once. One that is in no content is nothing to learn, so it does not count: people can upload as many as they like.
     */
    @ApplicationModuleListener
    fun on(event: MediaRecordWorkedOnEvent) {
        val contentIds = media.contentIdsByMediaRecordIds(listOf(event.mediaRecordId))[event.mediaRecordId].orEmpty()
        val usedIn = coursesOf(contentIds).ifEmpty { return }
        val attended = courses.membershipsOfUser(event.userId).filter { it.role == UserRoleInCourse.STUDENT }.map { it.courseId }.toSet()
        val courseId = usedIn.firstOrNull { it in attended && features.isOn(Feature.XP, it) } ?: return
        forPlayer(event.userId, courseId) { player ->
            if (players.isFirst(player, "media:${event.mediaRecordId}", courseId)) {
                val units = players.takeToday(player, Daily.MEDIA_UNIT, settings.get(SELF_REPORTED_PER_DAY), mediaUnits(event.mediaRecordId))
                players.addXp(player, XpCause.MEDIA_UNIT, courseId, units)
            }
        }
    }

    /** No other module keeps the length of media, so it is remembered here. */
    @ApplicationModuleListener
    fun on(event: MediaRecordInfoEvent) {
        val units = event.durationSeconds?.let { (it / 60).roundToInt() } ?: event.pageCount ?: return
        jdbc.sql(
            """insert into gamification.media_length (media_record_id, units) values (?, ?)
               on conflict (media_record_id) do update set units = excluded.units""",
        ).params(event.mediaRecordId, units).update()
    }

    @ApplicationModuleListener
    fun on(event: MediaRecordDeletedEvent) {
        jdbc.sql("delete from gamification.media_length where media_record_id = ?").param(event.mediaRecordId).update()
    }

    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation != CrudOperation.DELETE || event.contentIds.isEmpty()) return
        jdbc.sql("delete from gamification.quiz_best where content_id in (:ids)").param("ids", event.contentIds).update()
    }

    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation != CrudOperation.DELETE) return
        COURSE_TABLES.forEach { jdbc.sql("delete from gamification.$it where course_id = ?").param(event.courseId).update() }
    }

    /** What covers all courses, such as coins and the player type, stays until everything of the user has to go. */
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val courseId = event.courseId
        if (courseId == null) {
            USER_TABLES.forEach { jdbc.sql("delete from gamification.$it where user_id = ?").param(event.userId).update() }
        } else if (courses.membershipsOfUser(event.userId).none { it.courseId == courseId }) {
            COURSE_TABLES.forEach { jdbc.sql("delete from gamification.$it where user_id = ? and course_id = ?").params(event.userId, courseId).update() }
        }
    }

    private fun isWithinDay(player: PlayerEntity, kind: Daily) = players.takeToday(player, kind, settings.get(CONTRIBUTIONS_PER_DAY)) > 0

    private fun coursesOf(contentIds: List<UUID>): List<UUID> = contents.contentsByIds(contentIds).map { it.metadata.courseId }.distinct()

    /** Media whose length is not known, or not yet, count as one minute or page. */
    private fun mediaUnits(mediaRecordId: UUID): Int =
        jdbc.sql("select units from gamification.media_length where media_record_id = ?").param(mediaRecordId)
            .query(Int::class.java).optional().orElse(1).coerceAtLeast(1)

    private fun forPlayer(userId: UUID, courseId: UUID, award: (PlayerEntity) -> Unit) {
        if (features.isAnythingOnFor(userId, courseId)) award(players.lock(userId))
    }

    private companion object {
        val COURSE_TABLES = listOf(
            "achievement_progress", "quest_set", "login_streak", "leaderboard_score", "recommendation", "tutor_message", "processed_event", "quiz_best",
        )

        /** The player comes first: that waits for rewards being given right now, so that these are deleted, too. */
        val USER_TABLES = listOf("player", "player_item", "player_type", "category_profile", "widget_settings", "daily_amount") + COURSE_TABLES
    }
}
