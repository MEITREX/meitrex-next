package de.unistuttgart.iste.meitrex.reward

import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.RewardChangeReason
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

/** A content of the course and what one user has done with it. */
class LearningState(
    val contentId: UUID,
    val suggestedDate: OffsetDateTime?,
    val rewardPoints: Int,
    val isLearned: Boolean = false,
    val isDueForReview: Boolean = false,
    val nextLearnDate: OffsetDateTime? = null,
    /** Newest first. */
    val attempts: List<ProgressLogItem> = emptyList(),
)

/** The attempt that changes the scores. */
class Attempt(val contentId: UUID, val number: Int, val success: Boolean, val correctness: Double)

class ScoreChange(val newValue: Int, val reason: RewardChangeReason, val contentIds: List<UUID>)

/**
 * How scores are calculated. Functions return null where a score stays as it is.
 *
 * Health falls every day while new contents are overdue and is regained by learning them. Fitness does the same for
 * contents that are due for repetition. Growth adds up the points of all learned contents, and power is growth and
 * strength with a bonus for health and fitness.
 */
class ScoreRules(
    val healthDecreasePerDay: Double = 0.5,
    val healthMaxDecrease: Double = 20.0,
    val fitnessDecreasePerDay: Double = 2.0,
    val fitnessMaxDecrease: Double = 20.0,
    val healthFitnessBonus: Double = 0.1,
    private val now: OffsetDateTime = OffsetDateTime.now(),
) {
    fun initialHealth(contents: List<LearningState>): Int = (MAX - healthDecrease(overdue(contents))).coerceIn(0, MAX)

    fun healthAfterOneDay(health: Int, contents: List<LearningState>): ScoreChange? {
        val overdue = overdue(contents)
        return change(health, health - healthDecrease(overdue), RewardChangeReason.CONTENT_DUE_FOR_LEARNING, overdue.map { it.contentId })
    }

    fun healthAfterAttempt(health: Int, contents: List<LearningState>, attempt: Attempt): ScoreChange? {
        if (!attempt.success) return null
        val stillOverdue = overdue(contents).count { it.contentId != attempt.contentId }
        val learnedBefore = contents.find { it.contentId == attempt.contentId }?.attemptsBefore(attempt).orEmpty().any { it.success }
        if (learnedBefore && stillOverdue > 0) return null
        val regained = ((MAX - health).toDouble() / (stillOverdue + 1)).roundToInt()
        return change(health, health + regained, RewardChangeReason.CONTENT_DONE, listOf(attempt.contentId))
    }

    fun fitnessAfterOneDay(fitness: Int, contents: List<LearningState>): ScoreChange? {
        val due = dueForRepetition(contents)
        val decrease = due.sumOf { content ->
            val correctness = content.attempts.firstOrNull()?.correctness ?: 1.0
            val days = content.nextLearnDate?.let { daysSince(it) + 1 } ?: 0 // the first day counts
            1 + fitnessDecreasePerDay * days * (1 - correctness.pow(2))
        }.coerceAtMost(fitnessMaxDecrease)
        return change(fitness, (fitness - decrease).roundToInt(), RewardChangeReason.CONTENT_DUE_FOR_REPETITION, due.map { it.contentId })
    }

    /** [wasDue]: the content was due for repetition until this attempt. */
    fun fitnessAfterAttempt(fitness: Int, contents: List<LearningState>, attempt: Attempt, wasDue: Boolean): ScoreChange? {
        val previous = contents.find { it.contentId == attempt.contentId }?.attemptsBefore(attempt)?.firstOrNull()
        val today = now.toLocalDate()
        // learning something new is about health; more than one repetition a day is not rewarded
        if (!attempt.success || previous == null || previous.timestamp.atZoneSameInstant(now.offset).toLocalDate() == today) return null
        val regained = if (wasDue) {
            val stillDue = dueForRepetition(contents).count { it.contentId != attempt.contentId }
            ((1 + attempt.correctness - previous.correctness) * (MAX - fitness) / (stillDue + 1)).roundToInt()
        } else {
            1
        }
        return change(fitness, fitness + regained, RewardChangeReason.CONTENT_REVIEWED, listOf(attempt.contentId))
    }

    fun growthAfterAttempt(growth: Int, contents: List<LearningState>, attempt: Attempt): ScoreChange? {
        val points = learnedPoints(contents)
        return if (points == growth) null else ScoreChange(points, RewardChangeReason.CONTENT_DONE, listOf(attempt.contentId))
    }

    /** Share of the points of the course the user has, from 0 to 1. */
    fun growthPercentage(contents: List<LearningState>): Double {
        val total = contents.sumOf { it.rewardPoints }
        return if (total == 0) 0.0 else learnedPoints(contents).toDouble() / total
    }

    fun power(power: Int, health: Int, fitness: Int, growth: Int, strength: Int): ScoreChange? {
        val newPower = ((growth + strength) * (1 + healthFitnessBonus * (0.01 * (health + fitness)))).roundToInt()
        return if (newPower == power) null else ScoreChange(newPower, RewardChangeReason.COMPOSITE_VALUE, emptyList())
    }

    fun dueForRepetition(contents: List<LearningState>) = contents.filter { it.isLearned && it.isDueForReview }

    private fun overdue(contents: List<LearningState>) =
        contents.filter { !it.isLearned && it.suggestedDate != null && it.suggestedDate.isBefore(now) }

    private fun healthDecrease(overdue: List<LearningState>): Int {
        val days = overdue.sumOf { daysSince(it.suggestedDate!!) + 1 } // the first day counts
        return floor(healthDecreasePerDay * days).coerceAtMost(healthMaxDecrease).toInt()
    }

    private fun learnedPoints(contents: List<LearningState>) = contents.filter { it.isLearned }.sumOf { it.rewardPoints }

    private fun daysSince(date: OffsetDateTime): Int = Duration.between(date, now).abs().toDays().toInt()

    /** There may already be newer attempts than the one being handled. */
    private fun LearningState.attemptsBefore(attempt: Attempt) = attempts.drop((attempts.size - attempt.number + 1).coerceAtLeast(0))

    private fun change(old: Int, new: Int, reason: RewardChangeReason, contentIds: List<UUID>): ScoreChange? =
        new.coerceIn(0, MAX).takeIf { it != old }?.let { ScoreChange(it, reason, contentIds) }

    private companion object {
        /** Health and fitness range from 0 to this. */
        const val MAX = 100
    }
}
