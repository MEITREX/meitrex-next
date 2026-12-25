package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class GamificationScenario {
    private val app = Meitrex.shared
    private val lecturer = app.signIn("lecturer", "course-creator")
    private val student = app.signIn("student")

    @Test
    fun `an administrator switches gamification off for one course and learning goes on`() {
        val (quietCourse, quietQuiz) = courseWithQuiz("Quiet course")
        val (playfulCourse, playfulQuiz) = courseWithQuiz("Playful course")
        assertThat(student.coursePage(quietCourse).quests()).isNotEmpty()

        assertThat(student.refusal(SWITCH, "id" to quietCourse, "value" to false)).isEqualTo("NoAccessToCourseException")
        lecturer.run(SWITCH, "id" to quietCourse, "value" to false)

        // everything on the page still has a valid answer
        val page = student.run(GAMIFIED_PAGE, "id" to quietCourse, "sameId" to quietCourse, "user" to student.id, "date" to LocalDate.now().toString())
        assertThat(page.list("/achievementsByCourseId")).isEmpty()
        assertThat(page.list("/publicSettings").single { it.text("/key") == "gamification.enabled" }.at("/value").asBoolean()).isFalse()
        assertThat(student.coursePage(quietCourse).quests()).isEmpty()
        assertThat(student.coursePage(playfulCourse).quests()).isNotEmpty()

        // learning counts as before, but earns nothing
        val before = student.experience()
        assertThat(student.answerQuiz(quietQuiz)).isTrue()
        app.settle()
        assertThat(student.experience()).isEqualTo(before)
        assertThat(student.coursePage(quietCourse).at("/coursesByIds/0/chapters/elements/0/userProgress/progress").asDouble()).isEqualTo(100.0)
        assertThat(student.answerQuiz(playfulQuiz)).isTrue()
        app.settle()
        assertThat(student.experience()).isGreaterThan(before)

        // back on, everything is there again
        lecturer.run("mutation(\$id: UUID!) { resetSetting(key: \"gamification.enabled\", courseId: \$id) { overriddenInCourse } }", "id" to quietCourse)
        assertThat(student.coursePage(quietCourse).quests()).isNotEmpty()
    }

    @Test
    fun `a user who wants no gamification gets none and disappears from the leaderboard`() {
        val (courseId, quizId) = courseWithQuiz("Serious course")
        student.run("mutation(\$id: UUID!) { updateSettings(userId: \$id, input: {gamification: ALL_GAMIFICATION_DISABLED}) { gamification } }", "id" to student.id)
        student.answerQuiz(quizId)
        app.settle()
        val page = student.run(GAMIFIED_PAGE, "id" to courseId, "sameId" to courseId, "user" to student.id, "date" to LocalDate.now().toString())
        assertThat(page.list("/achievementsByCourseId")).isEmpty()
        assertThat(page.list("/getAllTimeCourseLeaderboards").flatMap { it.list("/userScores") }).isEmpty()
        assertThat(student.coursePage(courseId).quests()).isEmpty()
        assertThat(student.experience()).isZero()
    }

    private fun courseWithQuiz(title: String): Pair<UUID, UUID> {
        val courseId = lecturer.createCourse(title)
        val quizId = lecturer.createQuiz(lecturer.createChapter(courseId, 1), "$title quiz", questions = 1)
        student.join(courseId)
        return courseId to quizId
    }

    private companion object {
        const val SWITCH = "mutation(\$id: UUID!, \$value: JSON!) { updateSetting(key: \"gamification.enabled\", value: \$value, courseId: \$id) { value } }"

        /** What the widgets around the course page ask for. */
        val GAMIFIED_PAGE = """
            query(${'$'}id: UUID!, ${'$'}sameId: ID!, ${'$'}user: ID!, ${'$'}date: String!) {
              achievementsByCourseId(courseId: ${'$'}id) { id name completed requiredCount completedCount }
              publicSettings(courseId: ${'$'}id) { key value }
              getUser(userID: ${'$'}user) { level xpValue requiredXP exceedingXP }
              getAllTimeCourseLeaderboards(courseID: ${'$'}sameId, date: ${'$'}date) { id title period userScores { id score user { id name } } }
              inventoryForUser { unspentPoints items { id equipped } }
              tutorImmersiveWidgetSpeechContent(courseId: ${'$'}id)
              coursesByIds(ids: [${'$'}id]) { widgetRecommendations { category requestFeedback } }
            }"""
    }
}
