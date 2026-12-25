package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.generated.dto.GamificationCategory
import de.unistuttgart.iste.meitrex.generated.dto.HexadAnswerInput
import de.unistuttgart.iste.meitrex.generated.dto.HexadStatement
import de.unistuttgart.iste.meitrex.generated.dto.Period
import de.unistuttgart.iste.meitrex.generated.dto.PlayerAnswerInput
import de.unistuttgart.iste.meitrex.generated.dto.PlayerType
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate

class RulesTest {
    private val curve = LevelCurve(40, 600.0)

    @ParameterizedTest
    @CsvSource("0,0", "1000,4", "2000,7", "3000,9", "6000,15", "9000,20", "1000000,40")
    fun `experience points give a level`(xp: Int, level: Int) = assertThat(curve.level(xp)).isEqualTo(level).let { }

    @Test
    fun `each level has a threshold and the highest one needs nothing more`() {
        assertThat(curve.threshold(20)).isEqualTo(8837.482010094142, within(1e-6))
        assertThat(curve.threshold(40)).isEqualTo(23283.269035830166, within(1e-6))
        assertThat(curve.missingToNextLevel(0)).isEqualTo(curve.threshold(1))
        assertThat(curve.missingToNextLevel(30_000)).isZero()
    }

    @ParameterizedTest
    @CsvSource("0.0,1,0", "0.2,1,20", "0.8,1,80", "1.0,1,100", "1.0,2,59", "0.8,2,48", "1.0,3,35", "5.0,2,297")
    fun `leaderboard points shrink with every attempt`(correctness: Double, attempt: Int, points: Double) {
        assertThat(leaderboardPoints(correctness, attempt, 100, 0.75)).isEqualTo(points)
    }

    @Test
    fun `periods start on Monday and on the first of the month`() {
        val day = LocalDate.of(2026, 12, 24)
        assertThat(Period.WEEKLY.startDate(day)).isEqualTo(LocalDate.of(2026, 12, 21))
        assertThat(Period.WEEKLY.startDate(LocalDate.of(2026, 12, 21))).isEqualTo(LocalDate.of(2026, 12, 21))
        assertThat(Period.MONTHLY.startDate(day)).isEqualTo(LocalDate.of(2026, 12, 1))
    }

    /** The agreement with both statements of a type; 4 for types left out. */
    private fun answers(vararg agreement: Pair<PlayerType, Pair<Int, Int>>): PlayerAnswerInput {
        val given = agreement.toMap()
        return PlayerAnswerInput(
            answers = HexadStatement.entries.groupBy { PlayerType.valueOf(it.name.substringBeforeLast('_')) }.flatMap { (type, statements) ->
                val (first, second) = given[type] ?: (4 to 4)
                listOf(HexadAnswerInput(statements[0], first), HexadAnswerInput(statements[1], second))
            },
        )
    }

    @Test
    fun `the value of a player type is the mean agreement with its statements`() {
        assertThat(hexadScores(answers(PlayerType.ACHIEVER to (7 to 7), PlayerType.PLAYER to (1 to 1), PlayerType.DISRUPTOR to (2 to 5)))).isEqualTo(
            mapOf(
                PlayerType.PHILANTHROPIST to 50.0, PlayerType.SOCIALISER to 50.0, PlayerType.FREE_SPIRIT to 50.0,
                PlayerType.ACHIEVER to 100.0, PlayerType.PLAYER to 0.0, PlayerType.DISRUPTOR to 2.5 / 6 * 100,
            ),
        )
    }

    @Test
    fun `the survey needs one answer from 1 to 7 to each statement`() {
        val all = answers().answers
        val wrong = listOf(all.drop(1), all + all.first(), all.drop(1) + all.last(), all.drop(1) + all.first().copy(agreement = 0), all.drop(1) + all.first().copy(agreement = 8))
        wrong.forEach { assertThatThrownBy { hexadScores(PlayerAnswerInput(answers = it)) }.isInstanceOf(InvalidInputException::class.java) }
        assertThat(hexadScores(PlayerAnswerInput(answers = all.shuffled()))).hasSize(6)
    }

    @ParameterizedTest
    @EnumSource(PlayerType::class)
    fun `everybody can be of every type`(type: PlayerType) {
        assertThat(strongest(hexadScores(answers(type to (5 to 4)))).map { it.name }).containsExactly(type.name)
    }

    @Test
    fun `one or two types can be the strongest, but not more`() {
        val (first, second, third) = PlayerType.entries
        // the same mean from different answers is the same value
        assertThat(strongest(hexadScores(answers(first to (7 to 4), second to (5 to 6)))).map { it.name }).containsExactlyInAnyOrder(first.name, second.name)
        assertThat(strongest(hexadScores(answers(first to (6 to 6), second to (6 to 6), third to (6 to 6))))).isEmpty()
        assertThat(strongest(hexadScores(answers()))).isEmpty()
    }

    @Test
    fun `player types change which category is wanted most`() {
        fun favourite(type: PlayerType) = categoryScores(hexadScores(answers(type to (7 to 7)))).maxBy { it.value }.key
        assertThat(favourite(PlayerType.SOCIALISER)).isEqualTo(GamificationCategory.SOCIALIZATION)
        assertThat(favourite(PlayerType.PLAYER)).isEqualTo(GamificationCategory.INCENTIVE)
        assertThat(favourite(PlayerType.PHILANTHROPIST)).isEqualTo(GamificationCategory.ALTRUISM)
        assertThat(favourite(PlayerType.FREE_SPIRIT)).isEqualTo(GamificationCategory.IMMERSION)
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 4, 6, 7])
    fun `whoever answers everything alike gets the neutral mix`(agreement: Int) {
        val scores = categoryScores(hexadScores(answers(*PlayerType.entries.map { it to (agreement to agreement) }.toTypedArray())))
        assertThat(scores.keys).isEqualTo(NEUTRAL_SCORES.keys)
        scores.forEach { (category, score) -> assertThat(score).isEqualTo(NEUTRAL_SCORES.getValue(category), within(1e-9)) }
    }

    @Test
    fun `preferences shift the shares clearly but nobody loses a category`() {
        val social = categoryScores(
            hexadScores(
                answers(
                    PlayerType.SOCIALISER to (7 to 7), PlayerType.PHILANTHROPIST to (7 to 6), PlayerType.ACHIEVER to (5 to 5),
                    PlayerType.FREE_SPIRIT to (5 to 4), PlayerType.PLAYER to (4 to 4), PlayerType.DISRUPTOR to (2 to 2),
                ),
            ),
        )
        assertThat(social.getValue(GamificationCategory.SOCIALIZATION)).isBetween(0.14, 0.16)
        assertThat(social.getValue(GamificationCategory.RISK_REWARD)).isBetween(0.09, 0.11)
        val extreme = PlayerType.entries.map { type -> categoryScores(PlayerType.entries.associateWith { if (it == type) 100.0 else 0.0 }) }
        assertThat(extreme.flatMap { it.values }).allMatch { it in 0.05..0.25 }
    }

    @Test
    fun `every category keeps a minimum share and all add up to one`() {
        val scores = GamificationCategory.entries.associateWith { 0.0 } + (GamificationCategory.ALTRUISM to 0.9) + (GamificationCategory.IMMERSION to 0.1)
        val shares = withMinimumShare(scores)
        assertThat(shares.values.sum()).isEqualTo(1.0, within(1e-9))
        assertThat(shares.values).allMatch { it >= 0.05 - 1e-9 }
        assertThat(shares.getValue(GamificationCategory.ALTRUISM)).isGreaterThan(shares.getValue(GamificationCategory.IMMERSION))
    }

    @Test
    fun `over time recommendations follow the shares and stay within what is allowed`() {
        val scores = GamificationCategory.entries.associateWith { 0.1 } + (GamificationCategory.ALTRUISM to 0.3)
        val counts = mutableMapOf<GamificationCategory, Int>()
        repeat(100) { counts.merge(mostWanted(scores, counts, GamificationCategory.entries.toSet())!!, 1, Int::plus) }
        assertThat(counts[GamificationCategory.ALTRUISM]).isBetween(29, 31)
        assertThat(mostWanted(scores, counts, setOf(GamificationCategory.IMMERSION))).isEqualTo(GamificationCategory.IMMERSION)
        assertThat(mostWanted(scores, counts, emptySet())).isNull()
    }

    @Test
    fun `follow-ups take three times as much and say so`() {
        val achievements = AchievementCatalogue().achievements.associateBy { it.id }
        val master = achievements.getValue("quiz-master")
        assertThat(master.describeAt(1)).isEqualTo("Complete 5 quizzes with a minimum score of 100 %.")
        assertThat(master.describeAt(3)).isEqualTo("Complete 45 quizzes with a minimum score of 100 %.")
        assertThat(master.nameAt(2)).isEqualTo("Quiz Master 2")
        assertThat(achievements.getValue("first-start").describeAt(1)).isEqualTo("Log in and complete the first chapter.")
        assertThat(achievements.getValue("first-start").hasFollowUps).isFalse()
        assertThat(achievements.getValue("quizzer").isReached(1, listOf(0, 4))).isTrue()
        assertThat(achievements.getValue("first-start").isReached(1, listOf(1, 0))).isFalse()
    }
}
