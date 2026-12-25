package de.unistuttgart.iste.meitrex.course

import de.unistuttgart.iste.meitrex.contracts.event.ChapterChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.course.service.ChapterAnnouncer
import de.unistuttgart.iste.meitrex.course.service.requireValidDates
import de.unistuttgart.iste.meitrex.generated.dto.UpdateChapterInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.testUser
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class ChapterTest : CourseTestBase() {
    @Autowired
    lateinit var announcer: ChapterAnnouncer

    @Autowired
    lateinit var transaction: TransactionTemplate

    @Autowired
    lateinit var settings: SettingsService

    @Test
    fun `an administrator creates, updates and deletes a chapter`() {
        val course = course()
        val tester = api.asUser(signedIn(lecturer))
        val dates = """startDate: "2025-01-01T00:00:00Z", endDate: "2099-01-01T00:00:00Z", suggestedStartDate: "2025-02-01T00:00:00Z""""
        val created = tester.document(
            """mutation { createChapter(input: { courseId: "${course.id}", title: "One", description: "d", number: 1, $dates })
                 { id title number suggestedEndDate course { id numberOfCourseMemberships } } }""",
        ).execute()
        val id = created.path("createChapter.id").entity(UUID::class.java).get()
        created.path("createChapter.course.id").entity(UUID::class.java).isEqualTo(course.id)
        created.path("createChapter.course.numberOfCourseMemberships").entity(Int::class.java).isEqualTo(1)

        tester.document(
            """mutation { updateChapter(input: { id: "$id", title: "Two", description: "d", number: 2, $dates }) { title number } }""",
        ).execute().path("updateChapter.title").entity(String::class.java).isEqualTo("Two")
        assertThat(queries.chaptersByIds(listOf(id)).single().number).isEqualTo(2)

        tester.document("""mutation { deleteChapter(id: "$id") }""").execute().path("deleteChapter").entity(UUID::class.java).isEqualTo(id)
        assertThat(count("chapter")).isZero()
        assertThat(published.of<ChapterChangeEvent>()).containsExactly(
            ChapterChangeEvent(listOf(id), CrudOperation.CREATE),
            ChapterChangeEvent(listOf(id), CrudOperation.UPDATE),
            ChapterChangeEvent(listOf(id), CrudOperation.DELETE),
        )
        tester.document("""mutation { deleteChapter(id: "$id") }""").execute().assertError("MeitrexNotFoundException")
    }

    @Test
    fun `blank and too long texts are rejected`() {
        val course = course()
        val tester = api.asUser(signedIn(lecturer))
        listOf(" " to "", "a".repeat(256) to "", "ok" to "a".repeat(3001)).forEach { (title, description) ->
            tester.document(
                """mutation { createChapter(input: { courseId: "${course.id}", title: "$title", description: "$description", number: 1,
                     startDate: "2025-01-01T00:00:00Z", endDate: "2099-01-01T00:00:00Z" }) { id } }""",
            ).execute().errors().satisfy { assertThat(it).isNotEmpty() }
        }
        assertThat(count("chapter")).isZero()
    }

    @Test
    fun `dates must be in order`() {
        fun day(n: Long) = now.plusDays(n)
        fun invalid(start: Long, end: Long, suggestedStart: Long?, suggestedEnd: Long?) = assertThatThrownBy {
            requireValidDates(day(start), day(end), suggestedStart?.let(::day), suggestedEnd?.let(::day))
        }.isInstanceOf(InvalidInputException::class.java)

        invalid(2, 1, null, null)
        invalid(1, 5, 6, null)
        invalid(1, 5, 0, null)
        invalid(1, 5, null, 0)
        invalid(1, 5, null, 6)
        invalid(1, 5, 4, 3)
        requireValidDates(day(1), day(5), day(2), null)
        requireValidDates(day(1), day(5), null, day(2))
        requireValidDates(day(1), day(5), day(2), day(3))
    }

    @Test
    fun `chapters come by number unless sorted otherwise`() {
        val course = course()
        chapter(course.id, "B", 2)
        chapter(course.id, "C", 3)
        chapter(course.id, "A", 1)
        chapter(course("Other").id, "X", 1)
        val tester = api.asUser(signedIn(addMember(course.id)))
        fun titles(arguments: String) = tester.document("""{ coursesByIds(ids: ["${course.id}"]) { chapters$arguments { elements { title } } } }""")
            .execute().path("coursesByIds[0].chapters.elements[*].title").entityList(String::class.java).get()

        assertThat(titles("")).containsExactly("A", "B", "C")
        assertThat(titles("""(sortBy: ["title"], sortDirection: [DESC])""")).containsExactly("C", "B", "A")
        assertThat(titles("(filter: { number: { greaterThan: 1 } }, pagination: { size: 1 })")).containsExactly("B")
    }

    @Test
    fun `only members read chapters`() {
        val course = course()
        api.asUser(testUser()).document("""{ coursesByIds(ids: ["${course.id}"]) { title chapters { elements { id } } } }""").execute()
            .assertError("NoAccessToCourseException")
    }

    @Test
    fun `a chapter is announced once when it opens, and not when it ends`() {
        val course = course()
        val chapter = scheduled(course.id, start = now.plusDays(1), end = now.plusDays(2))
        announcer.announce()
        assertThat(published.of<NotificationEvent>()).isEmpty()

        elapse(chapter, "start_date", now.minusHours(1))
        announcer.announce()
        announcer.announce()
        val opened = published.of<NotificationEvent>().single()
        assertThat(opened.courseId).isEqualTo(course.id)
        assertThat(opened.userIds).isEmpty()
        assertThat(opened.serverSource).isEqualTo(ServerSource.CHAPTER)
        assertThat(opened.title).isEqualTo("Chapter open: Chapter")
        assertThat(opened.link).isEqualTo("/courses/${course.id}")

        elapse(chapter, "end_date", now.minusMinutes(1))
        announcer.announce()
        assertThat(published.of<NotificationEvent>()).hasSize(1)
    }

    @Test
    fun `nothing is announced for hidden courses, switched off announcements and chapters entered late`() {
        val draft = course(published = false)
        elapse(scheduled(draft.id), "start_date", now.minusHours(1))
        val quiet = course()
        settings.set(ANNOUNCE_CHAPTER_START.key, false, quiet.id)
        elapse(scheduled(quiet.id), "start_date", now.minusHours(1))
        chapter(course().id) // started five days ago
        announcer.announce()
        assertThat(published.of<NotificationEvent>()).isEmpty()
    }

    @Test
    fun `a postponed chapter is announced again`() {
        val course = course()
        val chapter = chapter(course.id)
        chapters.update(UpdateChapterInput(chapter.id, "Later", "", 1, now.plusDays(1), now.plusDays(2)))
        elapse(chapter.id, "start_date", now.minusHours(1))
        announcer.announce()
        assertThat(published.of<NotificationEvent>().single().title).contains("Later")
    }

    @Test
    fun `an update that overlaps the announcement does not cause a second one`() {
        val course = course()
        val chapter = scheduled(course.id)
        val start = now.minusHours(1)
        elapse(chapter, "start_date", start)
        lateinit var announcing: CompletableFuture<Void>
        transaction.executeWithoutResult {
            chapters.update(UpdateChapterInput(chapter, "Renamed", "", 1, start, now.plusDays(2)))
            announcing = CompletableFuture.runAsync { announcer.announce() }
            runCatching { announcing.get(1, TimeUnit.SECONDS) } // waits for the update, or it would have been done by now
        }
        announcing.get(10, TimeUnit.SECONDS)
        announcer.announce()
        assertThat(published.of<NotificationEvent>()).hasSize(1)
        assertThat(queries.chaptersByIds(listOf(chapter)).single().title).isEqualTo("Renamed")
    }

    private fun scheduled(courseId: UUID, start: OffsetDateTime = now.plusDays(1), end: OffsetDateTime = now.plusDays(2)): UUID =
        chapters.create(chapterInput(courseId).copy(startDate = start, endDate = end)).id

    /** Stands in for time going by. */
    private fun elapse(chapterId: UUID, column: String, date: OffsetDateTime) {
        jdbc.update("update course.chapter set $column = ? where id = ?", date, chapterId)
    }
}
