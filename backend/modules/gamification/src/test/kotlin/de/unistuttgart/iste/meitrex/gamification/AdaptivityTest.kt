package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.ai.AiTask
import de.unistuttgart.iste.meitrex.contracts.event.HexadPlayerType
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.gamification.GamificationApi
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.GamificationCategory
import de.unistuttgart.iste.meitrex.generated.dto.HexadStatement
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.testUser
import io.mockk.every
import io.mockk.slot
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/** Survey, recommendations and the tutor widget. */
@ModuleTest
class AdaptivityTest(@Autowired val gamification: GamificationApi, @Autowired val recommendations: RecommendationService) : GamificationTest() {
    private fun evaluate(answers: String, id: UUID = student.id) =
        """mutation { evaluatePlayerHexadScore(userId: "$id", input: { $answers }) { defaultInput scores { type value } } }"""

    private fun answersOf(type: String) =
        "answers: [" + HexadStatement.entries.joinToString { "{ statement: $it, agreement: ${if (it.name.startsWith(type)) 7 else 4} }" } + "]"

    /** Of somebody who likes company. */
    private val answers = answersOf("SOCIALISER")

    private fun exists() = run("""{ PlayerHexadScoreExists(userId: "${student.id}") }""").path("PlayerHexadScoreExists").entity(Boolean::class.java).get()

    @Test
    fun `the survey sets the player type, and new answers replace it`() {
        val other = testUser()
        assertThat(exists()).isFalse()
        assertThat(gamification.playerTypes(student.id)).isEmpty()
        run(evaluate(answers)).path("evaluatePlayerHexadScore.defaultInput").entity(Boolean::class.java).isEqualTo(false)
        assertThat(exists()).isTrue()
        assertThat(gamification.playerTypes(student.id)).containsExactly(HexadPlayerType.SOCIALISER)
        run("""{ getPlayerHexadScoreById(userId: "${student.id}") { scores { value } } }""")
            .path("getPlayerHexadScoreById.scores[*].value").entityList(Double::class.java).containsExactly(50.0, 100.0, 50.0, 50.0, 50.0, 50.0)
        assertFails(evaluate("answers: [{ statement: PLAYER_2, agreement: 3 }]", other.id), "InvalidInputException", other)
        assertFails(evaluate("answers: [{ statement: PLAYER_2, agreement: 3 }]"), "InvalidInputException")
        assertThat(gamification.playerTypes(student.id)).containsExactly(HexadPlayerType.SOCIALISER)
        run(evaluate(answersOf("ACHIEVER"))).errors().verify()
        assertThat(gamification.playerTypes(student.id)).containsExactly(HexadPlayerType.ACHIEVER)
    }

    @Test
    fun `a skipped survey can be answered later`() {
        run(evaluate("answers: []")).path("evaluatePlayerHexadScore.scores[0].value").entity(Double::class.java).isEqualTo(50.0)
        assertThat(published.of<NotificationEvent>().single().link).isEqualTo("/?resumeSurvey=1")
        assertThat(gamification.playerTypes(student.id)).isEmpty()
        run(evaluate("noNotification: true, answers: []")).errors().verify()
        assertThat(published.of<NotificationEvent>()).hasSize(1)
        run(evaluate(answers)).errors().verify()
        assertThat(gamification.playerTypes(student.id)).containsExactly(HexadPlayerType.SOCIALISER)
    }

    @Test
    fun `the survey is private and can be switched off`() {
        for (other in listOf(testUser(), superUser())) {
            assertFails(evaluate(answers), "MissingGlobalPermissionsException", other)
            assertFails("""{ getPlayerHexadScoreById(userId: "${student.id}") { defaultInput } }""", "MissingGlobalPermissionsException", other)
            assertFails("""{ PlayerHexadScoreExists(userId: "${student.id}") }""", "MissingGlobalPermissionsException", other)
        }
        run(evaluate(answers)).errors().verify()
        run(evaluate("answers: []")).path("evaluatePlayerHexadScore.defaultInput").entity(Boolean::class.java).isEqualTo(false)
        assertThat(gamification.playerTypes(student.id)).containsExactly(HexadPlayerType.SOCIALISER)
        switchOff(Feature.PLAYER_TYPES)
        assertFails(evaluate(answers), "FeatureDisabledException")
        assertThat(gamification.playerTypes(student.id)).isEmpty()
        run("""{ getPlayerHexadScoreById(userId: "${student.id}") { defaultInput } }""")
            .path("getPlayerHexadScoreById.defaultInput").entity(Boolean::class.java).isEqualTo(true)
    }

    @Test
    fun `nobody is asked to take part in the survey while it is off, and skipping it always works`() {
        fun assertSkippable() {
            assertThat(exists()).isTrue()
            run(evaluate("answers: []")).path("evaluatePlayerHexadScore.defaultInput").entity(Boolean::class.java).isEqualTo(true)
            assertThat(jdbc.queryForObject("select count(*) from gamification.player_type", Int::class.java)).isZero()
            assertThat(published.of<NotificationEvent>()).isEmpty()
        }
        switchOff(Feature.PLAYER_TYPES)
        assertSkippable()
        set(Feature.PLAYER_TYPES.switch, true)
        assertThat(exists()).isFalse()
        choices[student.id] = Gamification.ALL_GAMIFICATION_DISABLED
        assertSkippable()
        choices.clear()
        assertThat(exists()).isFalse()
    }

    private fun widgets() = recommendations.widgets(student.id, listOf(courseId))[courseId].orEmpty()

    @Test
    fun `widgets are distinct, stable and only of kinds that are on`() {
        run("mutation { setCurrentUserWidgetSettings(settings: { numberOfRecommendations: 5, recommendationRefreshInterval: 12 }) { numberOfRecommendations } }").errors().verify()
        switchOff(Feature.LOTTERY)
        val chosen = widgets().map { it.category }
        assertThat(chosen).hasSize(5).doesNotHaveDuplicates().doesNotContain(GamificationCategory.RISK_REWARD)
        assertThat(widgets().map { it.category }).isEqualTo(chosen)
        jdbc.update("update gamification.recommendation set widgets_chosen_at = widgets_chosen_at - interval '1 day'")
        assertThat(widgets().map { it.category }).hasSize(5).isNotEqualTo(chosen)
        switchOff(Feature.PLAYER_TYPES)
        assertThat(widgets()).isEmpty()
    }

    @Test
    fun `widgets stay the same between two refreshes in any time zone`() {
        run("mutation { setCurrentUserWidgetSettings(settings: { numberOfRecommendations: 5, recommendationRefreshInterval: 12 }) { numberOfRecommendations } }").errors().verify()
        inEveryZone {
            jdbc.update("delete from gamification.recommendation")
            val chosen = widgets().map { it.category }
            assertThat(widgets().map { it.category }).isEqualTo(chosen)
        }
    }

    @Test
    fun `widgets for many courses read the user's choice once`() {
        val courseIds = List(3) { UUID.randomUUID() }
        assertThat(recommendations.widgets(student.id, courseIds)).hasSize(3)
        verify(exactly = 1) { userApi.settings(any()) }
    }

    @Test
    fun `widget settings have defaults and limits`() {
        run("{ currentUserWidgetSettings { numberOfRecommendations recommendationRefreshInterval } }")
            .path("currentUserWidgetSettings.recommendationRefreshInterval").entity(Int::class.java).isEqualTo(12)
        assertFails("mutation { setCurrentUserWidgetSettings(settings: { numberOfRecommendations: 2, recommendationRefreshInterval: 0 }) { numberOfRecommendations } }", "InvalidInputException")
    }

    @Test
    fun `feedback is asked for after a while and changes the score`() {
        assertThat(widgets()).hasSize(2).noneMatch { it.requestFeedback }
        jdbc.update("update gamification.category_score set adjusted_at = adjusted_at - interval '9 days'")
        assertThat(widgets()).allMatch { it.requestFeedback }
        val category = widgets().first().category
        fun score() = jdbc.queryForObject("select score from gamification.category_score where category = ?", Double::class.java, category.name)!!
        val before = score()
        run("mutation { sendRecommendationFeedback(category: $category, feedback: MORE_OFTEN) }").errors().verify()
        assertThat(score()).isGreaterThan(before)
        assertThat(widgets().first().requestFeedback).isFalse()
        assertThat(jdbc.queryForObject("select sum(score) from gamification.category_score", Double::class.java)).isBetween(0.999, 1.001)
        choices[student.id] = Gamification.GAMIFICATION_ENABLED
        assertThat(widgets()).hasSize(2).noneMatch { it.requestFeedback }
    }

    private fun speech() = run("""{ tutorImmersiveWidgetSpeechContent(courseId: "$courseId") }""").path("tutorImmersiveWidgetSpeechContent").entity(String::class.java).get()

    @Test
    fun `the tutor talks about recent work and asks the AI only when needed`() {
        val task = slot<AiTask>()
        every { aiApi.complete(capture(task)) } returnsMany listOf("Well done!", "Again!")
        contents = listOf(quiz("Joins", log = listOf(attempt(true, 0.75))))
        assertThat(speech()).isEqualTo("Well done!")
        assertThat(task.captured.userPrompt).contains("Joins", "75%", student.nickname).doesNotContain(student.lastName)
        assertThat(task.captured.systemPrompt).contains("Dino the Dinosaur")
        contents = listOf(quiz("Keys", log = listOf(attempt(true))))
        assertThat(speech()).isEqualTo("Well done!")
        jdbc.update("update gamification.tutor_message set created_at = created_at - interval '1 hour'")
        assertThat(speech()).isEqualTo("Again!")
        jdbc.update("update gamification.tutor_message set created_at = created_at - interval '1 hour'")
        assertThat(speech()).isEqualTo("Again!")
        verify(exactly = 2) { aiApi.complete(any()) }
    }

    @Test
    fun `the tutor has something to say without AI and nothing when switched off`() {
        every { aiApi.complete(any()) } returns null
        assertThat(speech()).isEqualTo("Let's work on some stuff!")
        assertThat(jdbc.queryForObject("select count(*) from gamification.tutor_message", Int::class.java)).isZero()
        switchOff(Feature.TUTOR_WIDGET, courseId)
        assertThat(speech()).isEmpty()
        assertFails("""{ tutorImmersiveWidgetSpeechContent(courseId: "$courseId") }""", "NoAccessToCourseException", testUser())
    }
}
