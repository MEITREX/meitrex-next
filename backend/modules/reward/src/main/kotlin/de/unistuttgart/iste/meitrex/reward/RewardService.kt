package de.unistuttgart.iste.meitrex.reward

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.contracts.reward.LearningProgressApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.RewardLogItem
import de.unistuttgart.iste.meitrex.generated.dto.RewardScore
import de.unistuttgart.iste.meitrex.generated.dto.RewardScores
import de.unistuttgart.iste.meitrex.generated.dto.ScoreboardItem
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

@Component
class RewardListener(private val service: RewardService) {
    @ApplicationModuleListener
    fun on(event: UserProgressUpdatedEvent) = service.countAttempt(event)

    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation == CrudOperation.DELETE) service.deleteCourse(event.courseId)
    }

    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) service.forgetContents(event.contentIds)
    }

    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) = service.deleteUser(event.userId, event.courseId)
}

/** Lets health and fitness fall once a day; the time is up to the operator. */
@Component
class DailyCalculation(
    private val service: RewardService,
    private val scores: RewardScoresRepository,
    private val courses: CourseApi,
    private val settings: SettingsService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${meitrex.reward.calculation-cron:0 0 3 * * *}")
    fun run() {
        val today = LocalDate.now()
        for (courseId in scores.coursesToCalculate(today).filter { settings.get(REWARDS_ENABLED, it) }) {
            try {
                // nobody can work on a course that has ended, so its scores stay as they are
                if (courses.courseById(courseId).endDate.isBefore(OffsetDateTime.now())) continue
                while (service.calculateNextUsers(courseId, today)) { /* one transaction for each batch */ }
            } catch (e: Exception) {
                log.error("Could not calculate the reward scores of course {}", courseId, e)
            }
        }
    }
}

/** Shared by those who write scores, exclusive for those who delete. */
private const val DELETION_LOCK = "hashtextextended('reward.deletion', 0)"

@Service
@Transactional
class RewardService(
    private val scores: RewardScoresRepository,
    private val logs: RewardLogRepository,
    private val contents: ContentApi,
    private val progress: LearningProgressApi,
    private val courses: CourseApi,
    private val users: UserApi,
    private val settings: SettingsService,
    private val jdbc: JdbcClient,
) {
    fun requireEnabled(courseId: UUID) {
        if (!settings.get(REWARDS_ENABLED, courseId)) throw FeatureDisabledException("The calculation of reward scores")
    }

    /** Creates the scores of a user who has none in one of the courses. */
    fun scoresOf(userId: UUID, courseIds: Collection<UUID>): Map<UUID, RewardScores> {
        val found = scores.findByUser(userId, courseIds)
        val missing = courseIds.toSet() - found.map { it.id.courseId }.toSet()
        missing.sorted().forEach { lockedWithStates(RewardScoresId(it, userId)) } // sorted, so that two requests cannot block each other
        val all = if (missing.isEmpty()) found else found + scores.findByUser(userId, missing)
        val log = logs.findByUserIdAndCourseIdInOrderByIdDesc(userId, courseIds).groupBy { it.courseId }
        return all.associate { it.id.courseId to it.toDto(log[it.id.courseId].orEmpty()) }
    }

    fun scoresOf(userId: UUID, courseId: UUID): RewardScores = scoresOf(userId, listOf(courseId)).getValue(courseId)

    /**
     * Highest power first; empty if the scoreboard or all scores are switched off. As on the leaderboards, users who have
     * left the course or switched gamification off for themselves are missing, even when they look at it themselves. Those
     * who teach are only listed if they have worked on something.
     */
    @Transactional(readOnly = true)
    fun scoreboard(courseId: UUID): List<ScoreboardItem> {
        if (!settings.get(REWARDS_ENABLED, courseId) || !settings.get(SCOREBOARD_ENABLED, courseId)) return emptyList()
        val roles = courses.membershipsInCourse(courseId).associate { it.userId to it.role }
        val ranked = scores.powerInCourse(courseId).filter { roles[it.userId] == UserRoleInCourse.STUDENT || it.userId in roles && it.power > 0 }
        return ranked.zip(users.settings(ranked.map { it.userId }))
            .filter { (_, chosen) -> chosen.gamification != Gamification.ALL_GAMIFICATION_DISABLED }
            .map { (score, _) -> ScoreboardItem(score.userId, score.power) }
    }

    /** Does nothing if the event has been counted before, or if the content has been deleted in the meantime. */
    fun countAttempt(event: UserProgressUpdatedEvent) {
        // also makes a simultaneous second delivery wait for the first
        val isNew = jdbc.sql("insert into reward.processed_progress (sequence_no) values (?) on conflict do nothing")
            .param(event.sequenceNo).update() == 1
        if (!isNew || !settings.get(REWARDS_ENABLED, event.courseId)) return

        holdOffDeletion()
        if (courses.chaptersByCourseId(event.courseId).none { it.id == event.chapterId }) return
        val (entity, states) = lockedWithStates(RewardScoresId(event.courseId, event.userId))
        if (states.none { it.contentId == event.contentId }) return
        val rules = settings.scoreRules(event.courseId)
        val attempt = Attempt(event.contentId, event.attempt, event.success, event.correctness)
        // progress is stored before the event arrives, so the content itself is no longer marked as due
        val wasDue = event.contentId in entity.dueForRepetition || states.any { it.contentId == event.contentId && it.isDueForReview }

        entity.apply(ScoreType.HEALTH, rules.healthAfterAttempt(entity.health, states, attempt))
        entity.apply(ScoreType.FITNESS, rules.fitnessAfterAttempt(entity.fitness, states, attempt, wasDue))
        entity.apply(ScoreType.GROWTH, rules.growthAfterAttempt(entity.growth, states, attempt))
        entity.growthPercentage = rules.growthPercentage(states)
        entity.updatePower(rules)
        if (event.success) entity.dueForRepetition -= event.contentId
    }

    /** Runs the daily calculation for some users that still need it today; false if there are none. */
    fun calculateNextUsers(courseId: UUID, today: LocalDate): Boolean {
        holdOffDeletion()
        val batch = scores.nextToCalculate(courseId, today)
        if (batch.isEmpty()) return false
        val states = states(courseId, batch.map { it.id.userId })
        val rules = settings.scoreRules(courseId)
        batch.forEach {
            it.calculateDay(states(it.id.userId), rules)
            it.calculatedOn = today
        }
        return true
    }

    fun deleteCourse(courseId: UUID) {
        lockForDeletion()
        jdbc.sql("delete from reward.reward_scores where course_id = ?").param(courseId).update() // the log goes with it
    }

    /** Deletes the scores in all courses, or in one unless the user is a member again. The log goes with them. */
    fun deleteUser(userId: UUID, courseId: UUID?) {
        lockForDeletion()
        if (courseId == null) {
            jdbc.sql("delete from reward.reward_scores where user_id = ?").param(userId).update()
        } else if (!isMember(userId, courseId)) {
            jdbc.sql("delete from reward.reward_scores where user_id = ? and course_id = ?").params(userId, courseId).update()
        }
    }

    private fun isMember(userId: UUID, courseId: UUID) = courses.membershipsInCourse(courseId).any { it.userId == userId }

    /** Asking for scores creates them, which must not happen for people whose data was deleted. */
    fun requireScoresOrMembership(userId: UUID, courseId: UUID) {
        if (!scores.existsById(RewardScoresId(courseId, userId)) && !isMember(userId, courseId)) {
            throw MeitrexNotFoundException("Reward scores of user", userId)
        }
    }

    /** Removes the ids; the scores users have reached stay. */
    fun forgetContents(ids: List<UUID>) {
        if (ids.isEmpty()) return
        lockForDeletion()
        for ((table, column) in listOf("reward_scores" to "due_for_repetition", "reward_log" to "content_ids")) {
            jdbc.sql(
                """update reward.$table set $column = array(select id from unnest($column) id where id not in (:ids))
                   where exists (select from unnest($column) id where id in (:ids))""",
            ).param("ids", ids).update()
        }
    }

    /** Until commit, no course or content is deleted here. So after this, what the other modules still have can be used. */
    private fun holdOffDeletion() = jdbc.sql("select pg_advisory_xact_lock_shared($DELETION_LOCK)").query { }

    /** Waits for the scores that are being written, so that the deletion includes them. */
    private fun lockForDeletion() = jdbc.sql("select pg_advisory_xact_lock($DELETION_LOCK)").query { }

    private fun RewardScoresEntity.calculateDay(states: List<LearningState>, rules: ScoreRules) {
        apply(ScoreType.HEALTH, rules.healthAfterOneDay(health, states))
        apply(ScoreType.FITNESS, rules.fitnessAfterOneDay(fitness, states))
        growthPercentage = rules.growthPercentage(states)
        updatePower(rules)
        dueForRepetition = rules.dueForRepetition(states).map { it.contentId }
    }

    private fun RewardScoresEntity.updatePower(rules: ScoreRules) =
        apply(ScoreType.POWER, rules.power(power, health, fitness, growth, strength))

    private fun RewardScoresEntity.apply(type: ScoreType, change: ScoreChange?) {
        if (change == null) return
        val property = when (type) {
            ScoreType.HEALTH -> this::health
            ScoreType.FITNESS -> this::fitness
            ScoreType.GROWTH -> this::growth
            ScoreType.STRENGTH -> this::strength
            ScoreType.POWER -> this::power
        }
        logs.save(
            RewardLogEntity(
                id.courseId, id.userId, type, OffsetDateTime.now(), property.get(), change.newValue, change.reason, change.contentIds,
            ),
        )
        property.set(change.newValue)
    }

    /**
     * The scores of the user, created if necessary, and what they depend on. The scores are locked before the rest is
     * read, otherwise the slower one of two events could overwrite the result of the newer one with older data. Throws
     * if the scores do not exist and the course neither.
     */
    private fun lockedWithStates(id: RewardScoresId): Pair<RewardScoresEntity, List<LearningState>> {
        holdOffDeletion()
        val existing = scores.findLocked(id)
        if (existing == null) courses.courseById(id.courseId)
        val isNew = existing == null && create(id)
        val entity = existing ?: scores.findLocked(id)!!
        val states = states(id.courseId, id.userId)
        if (isNew) entity.health = settings.scoreRules(id.courseId).initialHealth(states)
        return entity to states
    }

    /** Two requests may do this at the same time: the second one waits and gets false. */
    private fun create(id: RewardScoresId): Boolean = jdbc.sql(
        """insert into reward.reward_scores
               (course_id, user_id, health, fitness, growth, growth_percentage, strength, power, due_for_repetition)
           values (?, ?, 100, 100, 0, 0, 0, 0, '{}') on conflict do nothing""",
    ).params(id.courseId, id.userId).update() == 1

    private fun states(courseId: UUID, userId: UUID): List<LearningState> = states(courseId, listOf(userId))(userId)

    private fun states(courseId: UUID, userIds: List<UUID>): (UUID) -> List<LearningState> {
        val contents = contents.contentsByCourseId(courseId)
        val progress = progress.progressInCourse(courseId, userIds)
        return { userId -> contents.withProgress(progress[userId].orEmpty().associateBy { it.contentId }) }
    }

    private fun List<Content>.withProgress(byContent: Map<UUID, UserProgressData>) = map {
        val progress = byContent[it.id]
        LearningState(
            contentId = it.id,
            suggestedDate = it.metadata.suggestedDate,
            rewardPoints = it.metadata.rewardPoints,
            isLearned = progress?.isLearned ?: false,
            isDueForReview = progress?.isDueForReview ?: false,
            nextLearnDate = progress?.nextLearnDate,
            attempts = progress?.log.orEmpty().filterNotNull(),
        )
    }

    private fun RewardScoresEntity.toDto(log: List<RewardLogEntity>): RewardScores {
        val byType = log.groupBy({ it.score }) {
            RewardLogItem(it.date, it.newValue - it.oldValue, it.oldValue, it.newValue, it.reason, it.contentIds)
        }
        fun score(type: ScoreType, value: Int, percentage: Double = 0.0) = RewardScore(value, percentage, byType[type].orEmpty())
        return RewardScores(
            health = score(ScoreType.HEALTH, health),
            fitness = score(ScoreType.FITNESS, fitness),
            growth = score(ScoreType.GROWTH, growth, growthPercentage),
            strength = score(ScoreType.STRENGTH, strength),
            power = score(ScoreType.POWER, power),
        )
    }
}
