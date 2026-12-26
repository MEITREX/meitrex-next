package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordWorkedOnEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.generated.dto.HexadStatement
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@ModuleTest
class DeletionTest(@Autowired val quests: QuestService, @Autowired val recommendations: RecommendationService) : GamificationTest() {
    private val other = userInCourse(courseId)

    /** Of every table with ids of users or, if [inCourse], of those with ids of courses as well. */
    private fun rowsOf(user: LoggedInUser, inCourse: Boolean = false): Map<String, List<String>> = jdbc.queryForList(
        """select table_name from information_schema.columns where table_schema = 'gamification'
           group by table_name having bool_or(column_name = 'user_id') and (bool_or(column_name = 'course_id') or not ?)""",
        String::class.java, inCourse,
    ).filterNotNull().associateWith {
        val course = if (inCourse) "and t.course_id = '$courseId'" else ""
        jdbc.queryForList("select t::text from gamification.$it t where user_id = ? $course order by 1", String::class.java, user.id).filterNotNull()
    }

    private fun Map<String, List<String>>.filled() = filterValues { it.isNotEmpty() }.keys

    /** Leaves something in every table. */
    private fun useEverything(user: LoggedInUser) {
        every { aiApi.complete(any()) } returns "Well done!"
        val answers = HexadStatement.entries.joinToString { "{ statement: $it, agreement: 5 }" }
        listOf(
            """mutation { evaluatePlayerHexadScore(userId: "${user.id}", input: { answers: [$answers] }) { defaultInput } }""",
            "mutation { setCurrentUserWidgetSettings(settings: { numberOfRecommendations: 3, recommendationRefreshInterval: 12 }) { numberOfRecommendations } }",
            """mutation { loginUser(courseId: "$courseId") }""",
            """{ tutorImmersiveWidgetSpeechContent(courseId: "$courseId") }""",
        ).forEach { run(it, user).errors().verify() }
        quests.daily(user.id, listOf(courseId))
        recommendations.widgets(user.id, listOf(courseId))
        val file = UUID.randomUUID().also { mediaLinks[it] = listOf(contents.single().id) }
        publish(progress(contents.single(), responses = 10, user = user), MediaRecordWorkedOnEvent(user.id, file, false))
    }

    private fun bothUseEverything() {
        members += other.id
        contents = listOf(quiz())
        listOf(student, other).forEach { useEverything(it) }
        val all = rowsOf(student)
        assertThat(all.filled()).isEqualTo(all.keys).hasSize(16)
    }

    @Test
    fun `nothing of a deleted user is left and others keep everything`() {
        bothUseEverything()
        val before = rowsOf(other)
        repeat(2) { publish(UserDataDeletionEvent(student.id, null)) }
        assertThat(rowsOf(student).filled()).isEmpty()
        assertThat(rowsOf(other)).isEqualTo(before)
        val questsLeft = jdbc.queryForObject("select count(*) from gamification.quest", Int::class.java)
        assertThat(quests.daily(other.id, listOf(courseId)).getValue(courseId).quests).isNotEmpty().hasSize(questsLeft!!)
        members -= student.id
        run("""{ getAllTimeCourseLeaderboards(courseID: "$courseId", date: "2026-01-01") { userScores { user { refUserID } } } }""", other)
            .path("getAllTimeCourseLeaderboards[0].userScores[*].user.refUserID").entityList(UUID::class.java).containsExactly(other.id)
        publish(progress(contents.single(), responses = 10, user = other, wasDue = true))
        assertThat(xp(other)).isGreaterThan(20 + 2)
    }

    @Test
    fun `what belongs to a course goes with it, but not what covers all courses`() {
        bothUseEverything()
        val before = rowsOf(other)
        val everywhere = rowsOf(student) - rowsOf(student, inCourse = true).keys
        publish(UserDataDeletionEvent(student.id, courseId))
        assertThat(rowsOf(student, inCourse = true).filled()).describedAs("still a member").isNotEmpty()
        publish(UserDataDeletionEvent(student.id, UUID.randomUUID()))
        assertThat(rowsOf(student, inCourse = true).filled()).describedAs("another course").isNotEmpty()

        members -= student.id
        publish(UserDataDeletionEvent(student.id, courseId))
        assertThat(rowsOf(student, inCourse = true).filled()).isEmpty()
        assertThat(rowsOf(student).filterKeys { it in everywhere }).isEqualTo(everywhere)
        assertThat(everywhere.keys).containsExactlyInAnyOrder("player", "player_item", "player_type", "player_type_score", "category_profile", "category_score", "widget_settings", "daily_amount")
        assertThat(rowsOf(other)).isEqualTo(before)
        assertThat(xp()).isEqualTo(20 + 2)
    }
}
