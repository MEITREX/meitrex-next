package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

/** The largest queries of the frontend must not send more statements the more a course holds. */
class CoursePageScenario {
    private val app = Meitrex.shared
    private val lecturer = app.signIn("lecturer", "course-creator")
    private val student = app.signIn("student")

    @Test
    fun `the number of statements does not grow with the course`() {
        val courseId = lecturer.createCourse("Growing course")
        fill(courseId, chapters = 1..2)
        repeat(3) { app.signIn("classmate").join(courseId) }
        student.join(courseId)
        app.settle()

        val pages = listOf(
            Page("student-course-page", student, "id" to courseId),
            Page("lecturer-course-page", lecturer, "courseId" to courseId),
            Page("student-dashboard", student),
        )
        val small = pages.associateWith { it.statements() }
        fill(courseId, chapters = 3..6)
        repeat(5) { app.signIn("classmate").join(courseId) }
        app.settle()
        val large = pages.associateWith { it.statements() }

        pages.forEach { page ->
            val before = small.getValue(page)
            val after = large.getValue(page)
            println("${page.name}: ${before.size} statements for 2 chapters, ${after.size} for 6")
            assertThat(after.size).describedAs("${page.name}, statements by frequency:\n${after.byFrequency()}").isLessThanOrEqualTo(before.size + 2)
            assertThat(after.size).describedAs("${page.name}, statements by frequency:\n${after.byFrequency()}").isLessThanOrEqualTo(LIMIT)
        }
    }

    private fun fill(courseId: UUID, chapters: IntRange) = chapters.forEach { number ->
        val chapterId = lecturer.createChapter(courseId, number)
        val record = lecturer.uploadPdf("slides-$number.pdf")
        val required = listOf(
            lecturer.createMediaContent(chapterId, "Slides $number", listOf(record)),
            lecturer.createQuiz(chapterId, "Quiz $number", questions = 2, skill = "Skill $number"),
        )
        val sectionId = lecturer.createSection(chapterId, "Section $number")
        lecturer.createStage(sectionId, required)
        lecturer.createStage(sectionId, listOf(lecturer.createFlashcards(chapterId, "Cards $number", cards = 2, skill = "Skill $number")))
        lecturer.createMediaContent(chapterId, "Further reading $number", emptyList())
    }

    private inner class Page(val name: String, val client: Client, vararg val variables: Pair<String, Any?>) {
        /** The best of three, because the first request of a day also creates quests and scores. */
        fun statements(): List<String> = List(3) { app.statements.during { client.run(documentOf(name), *variables) } }.minBy { it.size }
    }

    private fun List<String>.byFrequency() = groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.joinToString("\n") { "${it.value} x ${it.key}" }

    private companion object {
        const val LIMIT = 60
    }
}
