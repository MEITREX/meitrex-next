package de.unistuttgart.iste.meitrex.reward

import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.RewardChangeReason
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Numbers from the tests of the old service and from the examples in its documentation. */
class ScoreRulesTest {
    private val now = OffsetDateTime.of(2026, 5, 20, 15, 0, 0, 0, ZoneOffset.UTC)
    private val rules = ScoreRules(now = now)
    private val id = UUID.randomUUID()

    private fun log(daysAgo: Long, correctness: Double = 1.0, success: Boolean = true) =
        ProgressLogItem(now.minusDays(daysAgo), success, correctness, 0, null)

    private fun new(daysOverdue: Long, id: UUID = UUID.randomUUID()) = LearningState(id, now.minusDays(daysOverdue), 10)

    private fun learned(due: Boolean, vararg log: ProgressLogItem, overdue: Long = 0, id: UUID = UUID.randomUUID()) =
        LearningState(id, null, 10, isLearned = true, isDueForReview = due, nextLearnDate = now.minusDays(overdue), attempts = log.toList())

    private fun attempt(number: Int = 1, success: Boolean = true, correctness: Double = 1.0) = Attempt(id, number, success, correctness)

    // --- health ---

    @Test
    fun `health falls with overdue contents`() {
        fun after(health: Int, vararg contents: LearningState) = rules.healthAfterOneDay(health, contents.toList())?.newValue
        assertThat(after(100, new(1))).isEqualTo(99)
        assertThat(after(100, new(7), new(7))).isEqualTo(92)
        assertThat(after(100, *Array(5) { new(10) })).isEqualTo(80)
        assertThat(after(1, new(100))).isEqualTo(0)
        assertThat(after(0, new(100))).isNull()
        assertThat(after(100)).isNull()
        assertThat(after(100, new(-1))).isNull()
        assertThat(after(100, learned(due = true, log(1)))).isNull()

        val change = rules.healthAfterOneDay(100, listOf(new(1, id), new(-1)))!!
        assertThat(change.reason).isEqualTo(RewardChangeReason.CONTENT_DUE_FOR_LEARNING)
        assertThat(change.contentIds).containsExactly(id)
    }

    @Test
    fun `health starts lower if contents are overdue already`() {
        assertThat(rules.initialHealth(listOf(new(1), new(5), new(10)))).isEqualTo(91)
        assertThat(rules.initialHealth(emptyList())).isEqualTo(100)
    }

    @Test
    fun `learning regains health in proportion to what is still overdue`() {
        val done = learned(due = false, log(0), id = id)
        assertThat(rules.healthAfterAttempt(50, listOf(done), attempt())!!.newValue).isEqualTo(100)
        assertThat(rules.healthAfterAttempt(70, listOf(done, new(1)), attempt())!!.newValue).isEqualTo(85)
        assertThat(rules.healthAfterAttempt(100, listOf(done), attempt())).isNull()
        assertThat(rules.healthAfterAttempt(50, listOf(new(1, id)), attempt(success = false))).isNull()
    }

    @Test
    fun `repeating something known does not make up for overdue contents`() {
        val repeated = learned(due = false, log(0), log(1), id = id)
        assertThat(rules.healthAfterAttempt(50, listOf(repeated, new(1)), attempt(number = 2))).isNull()
        assertThat(rules.healthAfterAttempt(50, listOf(repeated), attempt(number = 2))!!.newValue).isEqualTo(100)
    }

    // --- fitness ---

    @Test
    fun `fitness falls with contents due for repetition`() {
        fun after(fitness: Int, vararg contents: LearningState) = rules.fitnessAfterOneDay(fitness, contents.toList())?.newValue
        assertThat(after(100, learned(due = true, log(0)))).isEqualTo(99)
        assertThat(after(100, *Array(5) { learned(due = true, log(0, 0.95), overdue = 10) })).isEqualTo(84)
        assertThat(after(0, learned(due = true, log(0)))).isNull()
        assertThat(after(100)).isNull()
        assertThat(after(100, learned(due = false, log(1), overdue = -1))).isNull()
        assertThat(after(100, new(3))).isNull()

        val change = rules.fitnessAfterOneDay(100, listOf(learned(due = true, log(0), id = id), learned(due = false, log(0)), new(1)))!!
        assertThat(change.reason).isEqualTo(RewardChangeReason.CONTENT_DUE_FOR_REPETITION)
        assertThat(change.contentIds).containsExactly(id)
    }

    private fun repeat(fitness: Int, attempt: Attempt, before: ProgressLogItem, wasDue: Boolean = true, others: List<LearningState> = emptyList()) =
        rules.fitnessAfterAttempt(fitness, listOf(learned(false, log(0), before, id = id)) + others, attempt, wasDue)?.newValue

    @Test
    fun `repeating what was due regains fitness`() {
        val another = listOf(learned(due = true, log(1)))
        assertThat(repeat(50, attempt(2), log(1), others = another)).isEqualTo(75)
        assertThat(repeat(0, attempt(2), log(1, 0.5), others = another)).isEqualTo(75)
        assertThat(repeat(0, attempt(2, correctness = 0.0), log(1, 0.5), others = another)).isEqualTo(25)
        assertThat(repeat(90, attempt(2), log(1, 0.5), others = another)).isEqualTo(98) // 97.5 in the documentation
        assertThat(repeat(100, attempt(2), log(1), others = another)).isNull()
        assertThat(repeat(50, attempt(2, success = false, correctness = 0.5), log(1), others = another)).isNull()
    }

    @Test
    fun `other repetitions add one point, once a day`() {
        assertThat(repeat(50, attempt(2), log(1), wasDue = false)).isEqualTo(51)
        assertThat(repeat(100, attempt(2), log(1), wasDue = false)).isNull()
        assertThat(repeat(50, attempt(2), log(0), wasDue = false)).isNull()
        assertThat(repeat(50, attempt(2), log(0))).isNull()
        // the first attempt, seen when there is a second one already
        assertThat(repeat(50, attempt(1), log(1))).isNull()
    }

    // --- growth and power ---

    @Test
    fun `growth adds up the points of learned contents`() {
        val contents = listOf(learned(false), LearningState(UUID.randomUUID(), null, 10), LearningState(id, null, 20, isLearned = true))
        assertThat(rules.growthAfterAttempt(0, contents, attempt())!!.newValue).isEqualTo(30)
        assertThat(rules.growthAfterAttempt(30, contents, attempt())).isNull()
        assertThat(rules.growthPercentage(contents)).isEqualTo(0.75)
        assertThat(rules.growthPercentage(emptyList())).isZero()
    }

    @Test
    fun `health and fitness add to power`() {
        assertThat(rules.power(0, 100, 100, 10, 10)!!.newValue).isEqualTo(24)
        assertThat(rules.power(24, 100, 0, 10, 10)!!.newValue).isEqualTo(22)
        assertThat(rules.power(24, 100, 100, 10, 10)).isNull()
        assertThat(ScoreRules(healthFitnessBonus = 0.0).power(0, 100, 100, 10, 10)!!.newValue).isEqualTo(20)
    }
}
