package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.util.UUID

class ProgrammingScenario {
    private val app = Meitrex.shared
    private val lecturer = app.signIn("lecturer", "course-creator")
    private val student = app.signIn("student")
    private val agent = BuildAgent(app, lecturer)

    @Test
    fun `new total credits change exercise, assignment and gradings together`() {
        val courseId = lecturer.createCourse("Algorithms")
        val chapterId = lecturer.createChapter(courseId, 1)
        student.join(courseId)
        val exercise = lecturer.run(
            """mutation(${'$'}assessment: CreateAssessmentInput!) { createProgrammingAssessment(assessmentInput: ${'$'}assessment,
                 input: {shortName: "sorting", languageTemplate: "java-gradle", totalCredits: 8, requiredPercentage: 0.6}) { id } }""",
            "assessment" to assessment(chapterId, "Sorting", "ASSIGNMENT"),
        ).uuid("/createProgrammingAssessment/id")
        repeat(2) { agent.build(exercise, passed = 5) } // solution and template
        val repository = student.run("mutation(\$id: UUID!) { startProgrammingExercise(assessmentId: \$id) { repository { id } } }", "id" to exercise)
            .uuid("/startProgrammingExercise/repository/id")
        student.run("mutation(\$id: UUID!) { requestProgrammingBuild(repositoryId: \$id) { id } }", "id" to repository)
        agent.build(exercise, passed = 3)

        fun credits(total: Any) = lecturer.send(
            "mutation(\$id: UUID!, \$total: Float!) { updateProgrammingExercise(assessmentId: \$id, input: {totalCredits: \$total}) { totalCredits } }",
            "id" to exercise, "total" to total,
        )
        assertCredits(exercise, total = 8.0, achieved = 4.8)
        for (total in listOf(20.0, 4.0)) {
            assertThat(credits(total).has("errors")).isFalse()
            assertCredits(exercise, total, achieved = total * 3 / 5)
        }
        for (wrong in listOf(0, -1, 1e9)) assertThat(credits(wrong).has("errors")).describedAs("$wrong").isTrue()
        assertCredits(exercise, total = 4.0, achieved = 2.4)

        app.settle()
        val progress = student.run("query(\$id: UUID!) { contentsByIds(ids: [\$id]) { userProgressData { isLearned log { correctness } } } }", "id" to exercise)
        assertThat(progress.at("/contentsByIds/0/userProgressData/isLearned").asBoolean()).describedAs("3 of 5 are the required 60 %").isTrue()
        assertThat(progress.list("/contentsByIds/0/userProgressData/log")).describedAs("the share never changed").hasSize(1)
    }

    /** The exercise page and the grading pages, for both of them. */
    private fun assertCredits(exercise: UUID, total: Double, achieved: Double) {
        for (person in listOf(lecturer, student)) {
            val seen = person.run(
                """query(${'$'}id: UUID!) {
                     findAssignmentsByAssessmentIds(assessmentIds: [${'$'}id]) { totalCredits programmingExercise { totalCredits } }
                     getGradingsForAssignment(assessmentId: ${'$'}id) { studentId achievedCredits }
                   }""",
                "id" to exercise,
            )
            assertThat(seen.at("/findAssignmentsByAssessmentIds/0/totalCredits").asDouble()).isEqualTo(total)
            assertThat(seen.at("/findAssignmentsByAssessmentIds/0/programmingExercise/totalCredits").asDouble()).isEqualTo(total)
            val grading = seen.list("/getGradingsForAssignment").single()
            assertThat(grading.uuid("/studentId")).isEqualTo(student.id)
            assertThat(grading.at("/achievedCredits").asDouble()).isCloseTo(achieved, within(1e-9))
        }
    }
}
