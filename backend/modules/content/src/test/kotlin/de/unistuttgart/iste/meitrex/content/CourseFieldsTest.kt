package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.content.web.LinkFieldsController
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.Flashcard
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.Quiz
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevelLogItem
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.testing.membership
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import jakarta.persistence.EntityManagerFactory
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.SessionFactory
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.OffsetDateTime
import java.util.UUID

class CourseFieldsTest(
    @Autowired val fake: FakeCourseController,
    @Autowired val links: LinkFieldsController,
    @Autowired val entityManagerFactory: EntityManagerFactory,
) : ContentModuleTest() {
    @BeforeEach
    fun prepareFake() {
        fake.courses = listOf(course(courseId), course(otherCourseId))
        fake.chapters = listOf(chapter(chapterId, courseId), chapter(secondChapterId, courseId))
    }

    private fun queryCourse(fields: String, user: LoggedInUser = student) = query("""{ coursesByIds(ids: ["$courseId"]) { $fields } }""", user)

    private fun loadCoursePage() = query(
        """query { coursesByIds(ids: ["$courseId"]) {
             userProgress { progress completedContents totalContents }
             skills { skillName }
             suggestions(amount: 3) { type content { id } }
             chapters { elements {
               userProgress { progress } achievableSkillTypes skills { skillName }
               contentsWithNoSection { id }
               contents { ...content }
               sections { name stages { requiredContentsProgress optionalContentsProgress isAvailableToBeWorkedOn
                                        requiredContents { ...content } optionalContents { ...content } } }
             } } } }
           fragment content on Content { id required isAvailableToBeWorkedOn metadata { name tagNames }
               userProgressData { isLearned nextLearnDate log { success } }
               ... on Assessment { items { associatedSkills { skillName } } } }""",
    )

    @Test
    fun `a course page shows progress, sections and skills`() {
        val (first, second) = List(2) { quiz("q$it") }
        val loose = media("loose", chapter = secondChapterId)
        val section = section()
        stage(section, listOf(first))
        stage(section, listOf(second))
        stage(section)
        succeed(first)
        val page = loadCoursePage()
        page.path("coursesByIds[0].userProgress").matchesJson("""{ "completedContents": 1, "totalContents": 3 }""")
        val chapter = "coursesByIds[0].chapters.elements"
        page.path("$chapter[*].userProgress.progress").entityList(Double::class.javaObjectType).containsExactly(50.0, 0.0)
        page.path("$chapter[0].achievableSkillTypes").entityList(String::class.java).containsExactly("REMEMBER")
        page.path("$chapter[*].skills[*].skillName").entityList(String::class.java).containsExactly("Loops")
        page.path("$chapter[0].contentsWithNoSection").entityList(Any::class.java).hasSize(0)
        assertThat(page.uuids("$chapter[1].contentsWithNoSection[*].id")).containsExactly(loose)
        page.path("$chapter[0].sections[0].stages[*].requiredContentsProgress").entityList(Double::class.javaObjectType).containsExactly(100.0, 0.0, 100.0)
        page.path("$chapter[0].sections[0].stages[*].isAvailableToBeWorkedOn").entityList(Boolean::class.javaObjectType).containsExactly(true, true, false)
        page.path("$chapter[0].sections[0].stages[0].requiredContents[0]")
            .matchesJson("""{ "required": true, "isAvailableToBeWorkedOn": true, "userProgressData": { "isLearned": true, "log": [{ "success": true }] } }""")
        assertThat(page.uuids("coursesByIds[0].suggestions[*].content.id")).containsExactly(second)
    }

    @Test
    fun `the number of queries does not grow with the course`() {
        val statistics = entityManagerFactory.unwrap(SessionFactory::class.java).statistics
        fun fill(contents: Int) = listOf(chapterId, secondChapterId).forEach { chapter ->
            val section = section(chapter)
            repeat(contents / 2) { stage(section, listOf(quiz("q$it", chapter)), listOf(media("m$it", chapter))) }
        }
        fun queries(): Long {
            statistics.clear()
            loadCoursePage().errors().verify()
            return statistics.prepareStatementCount
        }
        fill(4)
        val small = queries()
        repeat(4) { fill(10) }
        assertThat(queries()).describedAs("5 times the sections, 11 times the contents").isEqualTo(small)
    }

    @Test
    fun `suggestions for many courses take as many queries as for one`() {
        val statistics = entityManagerFactory.unwrap(SessionFactory::class.java).statistics
        val mine = media()
        stage(section(), listOf(mine))
        val other = media(chapter = otherChapterId)
        val otherAdmin = userInCourse(otherCourseId, UserRoleInCourse.ADMINISTRATOR)
        val section = query("""mutation { createSection(input: { chapterId: "$otherChapterId", name: "x" }) { id } }""", otherAdmin)
            .path("createSection.id").entity(UUID::class.java).get()
        query("""mutation { mutateSection(sectionId: "$section") { createStage(input: { requiredContents: ["$other"], optionalContents: [] }) { id } } }""", otherAdmin)
            .errors().verify()
        val user = testUser(memberships = arrayOf(membership(courseId), membership(otherCourseId)))

        fun suggested(vararg courseIds: UUID): Pair<List<UUID>, Long> {
            clearMocks(courses, answers = false)
            statistics.clear()
            val found = query("{ coursesByIds(ids: ${courseIds.toList().gql()}) { suggestions(amount: 3) { content { id } } } }", user)
                .uuids("coursesByIds[*].suggestions[*].content.id")
            verify(exactly = 1) { courses.chaptersByIds(any()) }
            verify(exactly = 1) { courses.membershipsOfUser(any(), any()) }
            return found to statistics.prepareStatementCount
        }
        val (one, queries) = suggested(courseId)
        val (both, queriesForBoth) = suggested(courseId, otherCourseId)
        assertThat(one).containsExactly(mine)
        assertThat(both).containsExactly(mine, other)
        assertThat(queriesForBoth).isEqualTo(queries)
    }

    @Test
    fun `chapters that have not started are shown to students but closed`() {
        val learned = media("learned")
        val new = media("new")
        val loose = media("loose")
        stage(section(), listOf(learned, new))
        succeed(learned)
        chapters = listOf(chapter(chapterId, courseId, OffsetDateTime.now().plusDays(1)), chapter(secondChapterId, courseId))

        fun suggested(user: LoggedInUser) = query(
            """{ coursesByIds(ids: ["$courseId"]) { suggestions(amount: 3) { content { id } } }
                 suggestionsByChapterIds(chapterIds: ["$chapterId"], amount: 3) { content { id } } }""",
            user,
        ).let { it.uuids("coursesByIds[0].suggestions[*].content.id") to it.uuids("suggestionsByChapterIds[*].content.id") }
        assertThat(suggested(student)).isEqualTo(emptyList<UUID>() to emptyList<UUID>())
        assertThat(suggested(admin)).isEqualTo(listOf(learned, new) to listOf(learned, new))

        val ids = listOf(learned, new, loose)
        for ((user, open) in listOf(student to setOf(learned), tutor to ids.toSet(), admin to ids.toSet())) {
            assertThat(contentApi.contentIdsAvailableTo(user.id, listOf(courseId)).toSet()).isEqualTo(open)
            assertThat(ids.filter { contentApi.isAvailableToBeWorkedOn(it, user.id) }.toSet()).isEqualTo(open)
        }
        val page = loadCoursePage()
        page.path("coursesByIds[0].chapters.elements[0].contents").entityList(Any::class.java).hasSize(3)
        page.path("coursesByIds[0].chapters.elements[0].sections[0].stages[0].isAvailableToBeWorkedOn")
            .entity(Boolean::class.javaObjectType).isEqualTo(false)
    }

    @Test
    fun `a chapter deleted a moment ago does not break the course`() {
        val doomed = media()
        val remaining = media(chapter = secondChapterId)
        chapters = chapters.filter { it.id != chapterId }
        every { courses.chaptersByIds(any()) } throws MeitrexNotFoundException("Chapter", chapterId)
        assertThat(contentApi.contentIdsAvailableTo(student.id, listOf(courseId))).containsExactly(remaining).doesNotContain(doomed)
    }

    @Test
    fun `course members only`() {
        val stranger = userInCourse(otherCourseId)
        for (field in listOf("userProgress { progress }", "skills { id }", "suggestions(amount: 1) { type }")) {
            queryCourse(field, stranger).fails("NoAccessToCourseException")
        }
        for (field in listOf("contents { id }", "contentsWithNoSection { id }", "sections { id }", "userProgress { progress }", "skills { id }", "achievableSkillTypes")) {
            queryCourse("chapters { elements { $field } }", stranger).fails("NoAccessToCourseException")
        }
    }

    @Test
    fun `links hide contents of other courses`() {
        val mine = quiz()
        val foreign = quiz(chapter = otherChapterId)
        val quizzes = listOf(mine, foreign, UUID.randomUUID()).map { id -> mockk<Quiz> { every { assessmentId } returns id } }
        assertThat(links.contentOfQuiz(quizzes, student).mapValues { it.value.id }).isEqualTo(mapOf(quizzes[0] to mine))

        val record = mockk<MediaRecord> { every { contentIds } returns listOf(foreign, mine) }
        assertThat(links.contentsOfMediaRecord(listOf(record), student).single().map { it?.id }).containsExactly(null, mine)

        val item = (contentApi.contentsByIds(listOf(mine)).single() as Assessment).items.single()
        val level = mockk<SkillLevelLogItem> { every { associatedItemId } returns item.id }
        assertThat(links.contentsOfSkillLevel(listOf(level), student).single().map { it?.id }).containsExactly(mine)

        val missing = UUID.randomUUID()
        val cards = listOf(item.id, missing).map { id -> mockk<Flashcard> { every { itemId } returns id } }
        assertThat(links.itemOfFlashcard(cards).map { it.id }).containsExactly(item.id, missing)
        assertThat(links.itemOfFlashcard(cards).first()).isEqualTo(item)
    }
}
