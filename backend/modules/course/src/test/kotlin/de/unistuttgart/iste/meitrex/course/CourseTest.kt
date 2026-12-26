package de.unistuttgart.iste.meitrex.course

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser.RealmRole
import de.unistuttgart.iste.meitrex.contracts.event.ChapterChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.testUser
import jakarta.persistence.EntityManagerFactory
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.SessionFactory
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

class CourseTest : CourseTestBase() {
    @Autowired
    lateinit var transaction: TransactionTemplate

    @Autowired
    lateinit var entityManagerFactory: EntityManagerFactory

    @Autowired
    lateinit var others: OtherModules

    private fun titles(user: LoggedInUser, arguments: String = ""): List<String> =
        api.asUser(user).document("{ courses$arguments { elements { title } } }").execute()
            .path("courses.elements[*].title").entityList(String::class.java).get()

    private fun createDocument(title: String = "New", description: String = "", start: String = "2025-01-01T00:00:00Z") = """
        mutation { createCourse(input: { title: "$title", description: "$description", startDate: "$start",
            endDate: "2099-01-01T00:00:00Z", published: true, startYear: 2025, yearDivision: FIRST_SEMESTER })
          { id title startYear yearDivision numberOfCourseMemberships chapters { elements { id } } memberships { userId role } } }"""

    @Test
    fun `the creator administrates the new course and can read it in the same request`() {
        val creator = testUser(realmRoles = setOf(RealmRole.COURSE_CREATOR))
        val response = api.asUser(creator).document(createDocument()).execute()

        response.path("createCourse.title").entity(String::class.java).isEqualTo("New")
        response.path("createCourse.yearDivision").entity(String::class.java).isEqualTo("FIRST_SEMESTER")
        response.path("createCourse.numberOfCourseMemberships").entity(Int::class.java).isEqualTo(1)
        response.path("createCourse.chapters.elements").entityList(Any::class.java).hasSize(0)
        response.path("createCourse.memberships[0].userId").entity(UUID::class.java).isEqualTo(creator.id)
        response.path("createCourse.memberships[0].role").entity(String::class.java).isEqualTo("ADMINISTRATOR")
        val id = response.path("createCourse.id").entity(UUID::class.java).get()
        assertThat(published.of<CourseChangeEvent>()).containsExactly(CourseChangeEvent(id, CrudOperation.CREATE))
        assertThat(published.of<UserCourseMembershipChangedEvent>())
            .containsExactly(UserCourseMembershipChangedEvent(creator.id, id, null, UserRoleInCourse.ADMINISTRATOR))
    }

    @Test
    fun `invalid courses are rejected`() {
        val tester = api.asUser(superUser())
        listOf(
            createDocument(title = " "),
            createDocument(title = "a".repeat(256)),
            createDocument(description = "a".repeat(3001)),
            createDocument(start = "2100-01-01T00:00:00Z"),
        ).forEach { document ->
            tester.document(document).execute().errors().satisfy { assertThat(it).isNotEmpty() }
        }
        assertThat(count("course")).isZero()
    }

    @Test
    fun `only course creators create courses`() {
        api.asUser(testUser()).document(createDocument()).execute().assertError("MissingGlobalPermissionsException")
        assertThat(count("course")).isZero()
    }

    @Test
    fun `an administrator updates the course`() {
        val course = course()
        val update = """mutation { updateCourse(input: { id: "${course.id}", title: "Changed", description: "d",
            startDate: "2025-01-01T00:00:00Z", endDate: "2099-01-01T00:00:00Z", published: false }) { title published startDate } }"""
        val response = api.asUser(signedIn(lecturer)).document(update).execute()
        response.path("updateCourse.title").entity(String::class.java).isEqualTo("Changed")
        assertThat(queries.courseById(course.id).published).isFalse()
        assertThat(published.of<CourseChangeEvent>()).contains(CourseChangeEvent(course.id, CrudOperation.UPDATE))
    }

    @ParameterizedTest
    @EnumSource(value = UserRoleInCourse::class, names = ["STUDENT", "TUTOR"])
    fun `students and tutors change nothing`(role: UserRoleInCourse) {
        val course = course()
        val chapter = chapter(course.id)
        val someone = addMember(course.id)
        val membership = """input: { userId: "$someone", courseId: "${course.id}", role: ADMINISTRATOR }"""
        val dates = """startDate: "2025-01-01T00:00:00Z", endDate: "2099-01-01T00:00:00Z""""
        val tester = api.asUser(signedIn(addMember(course.id, role)))
        listOf(
            """updateCourse(input: { id: "${course.id}", title: "x", description: "", $dates, published: true }) { id }""",
            """deleteCourse(id: "${course.id}")""",
            """createChapter(input: { courseId: "${course.id}", title: "x", description: "", number: 1, $dates }) { id }""",
            """updateChapter(input: { id: "${chapter.id}", title: "x", description: "", number: 1, $dates }) { id }""",
            """deleteChapter(id: "${chapter.id}")""",
            "createMembership($membership) { role }",
            """addCourseMembers(courseId: "${course.id}", users: ["$someone"], role: ADMINISTRATOR) { notFound }""",
            "updateMembership($membership) { role }",
            "deleteMembership($membership) { role }",
        ).forEach { tester.document("mutation { $it }").execute().assertError("NoAccessToCourseException") }
        val members = tester.document("""{ coursesByIds(ids: ["${course.id}"]) { memberships { userId } } }""").execute()
        if (role == UserRoleInCourse.STUDENT) members.assertError("NoAccessToCourseException")
        else members.path("coursesByIds[0].memberships").entityList(Any::class.java).hasSize(3) // tutors grade everybody
        assertThat(queries.membershipsInCourse(course.id)).hasSize(3)
        assertThat(queries.chaptersByCourseId(course.id).single().title).isEqualTo("Chapter")
    }

    @Test
    fun `deleting a course takes chapters and memberships with it and reports all of them`() {
        val course = course()
        val other = course("Other")
        val chapterIds = listOf(chapter(course.id).id, chapter(course.id, number = 2).id)
        val student = addMember(course.id)
        published.all.clear()

        api.asUser(signedIn(lecturer)).document("""mutation { deleteCourse(id: "${course.id}") }""").execute()
            .path("deleteCourse").entity(UUID::class.java).isEqualTo(course.id)

        assertThat(count("course")).isEqualTo(1)
        assertThat(count("chapter")).isZero()
        assertThat(queries.membershipsOfUser(lecturer).map { it.courseId }).containsExactly(other.id)
        assertThat(published.of<CourseChangeEvent>()).containsExactly(CourseChangeEvent(course.id, CrudOperation.DELETE))
        assertThat(published.of<ChapterChangeEvent>().single().chapterIds).containsExactlyInAnyOrderElementsOf(chapterIds)
        assertThat(published.of<UserCourseMembershipChangedEvent>()).containsExactlyInAnyOrder(
            UserCourseMembershipChangedEvent(student, course.id, UserRoleInCourse.STUDENT, null),
            UserCourseMembershipChangedEvent(lecturer, course.id, UserRoleInCourse.ADMINISTRATOR, null),
        )
    }

    @Test
    fun `courses are filtered, sorted and paginated`() {
        course("Beta", description = "first")
        course("alpha", description = "second")
        course("Gamma", description = "third")
        val user = superUser()

        assertThat(titles(user, """(sortBy: ["description"], sortDirection: [DESC])""")).containsExactly("Gamma", "alpha", "Beta")
        assertThat(titles(user, """(filter: { title: { contains: "ALPHA", ignoreCase: true } })""")).containsExactly("alpha")
        assertThat(titles(user, """(filter: { not: { title: { equals: "Beta" } } }, sortBy: ["title"])"""))
            .containsExactlyInAnyOrder("alpha", "Gamma")
        assertThat(titles(user, """(filter: { or: [{ title: { equals: "Beta" } }, { title: { equals: "Gamma" } }] })"""))
            .containsExactlyInAnyOrder("Beta", "Gamma")
        jdbc.update("update course.course set start_year = 2031 where title = 'Beta'")
        assertThat(titles(user, """(filter: { startYear: { equals: 2031 } })""")).containsExactly("Beta")
        assertThat(titles(user, """(filter: { and: [{ title: { equals: "Beta" } }, { title: { equals: "Gamma" } }] })""")).isEmpty()

        val page = api.asUser(user).document(
            """{ courses(sortBy: ["description"], pagination: { page: 1, size: 2 })
                 { elements { title } pagination { page size totalElements totalPages hasNext } } }""",
        ).execute()
        page.path("courses.elements[*].title").entityList(String::class.java).containsExactly("Gamma")
        page.path("courses.pagination").entity(Map::class.java)
            .isEqualTo(mapOf("page" to 1, "size" to 2, "totalElements" to 3, "totalPages" to 2, "hasNext" to false))
    }

    @Test
    fun `a filter has a limited size`() {
        val course = course("Beta")
        val user = signedIn(lecturer)
        val simple = """{ title: { equals: "Beta" } }"""
        fun either(number: Int) = "{ or: [${List(number) { simple }.joinToString()}] }"
        fun nested(levels: Int): String = if (levels == 1) simple else "{ and: [${nested(levels - 1)}] }"
        for (filter in listOf(either(49), nested(5))) assertThat(titles(user, "(filter: $filter)")).containsExactly("Beta")
        for (filter in listOf(either(50), nested(6), "{ and: [${either(24)}, ${either(24)}] }")) {
            api.asUser(user).document("{ courses(filter: $filter) { elements { id } } }").execute().assertError("InvalidInputException")
            api.asUser(user).document("""{ coursesByIds(ids: ["${course.id}"]) { chapters(filter: $filter) { elements { id } } } }""").execute()
                .assertError("InvalidInputException")
        }
    }

    @Test
    fun `sorting by an unknown field is an error the user can read`() {
        api.asUser(superUser()).document("""{ courses(sortBy: ["chapters.title"]) { elements { id } } }""").execute()
            .assertError("InvalidInputException")
    }

    @Test
    fun `unpublished courses are visible to members only`() {
        course("Public")
        val draft = course("Draft", published = false)
        val student = signedIn(addMember(draft.id))
        val byId = """{ coursesByIds(ids: ["${draft.id}"]) { title } }"""

        assertThat(titles(testUser())).containsExactly("Public")
        assertThat(titles(student)).containsExactlyInAnyOrder("Public", "Draft")
        assertThat(titles(superUser())).containsExactlyInAnyOrder("Public", "Draft")
        api.asUser(testUser()).document(byId).execute().assertError("MeitrexNotFoundException")
        api.asUser(student).document(byId).execute().path("coursesByIds[0].title").entity(String::class.java).isEqualTo("Draft")
    }

    @Test
    fun `coursesByIds keeps the order and fails for unknown ids`() {
        val ids = listOf(course("A").id, course("B").id).reversed()
        assertThat(queries.coursesByIds(ids).map { it.id }).isEqualTo(ids)
        api.asUser(testUser()).document("""{ coursesByIds(ids: ["${ids[0]}", "${UUID.randomUUID()}"]) { id } }""").execute()
            .assertError("MeitrexNotFoundException")
    }

    @Test
    fun `a missing course does not spoil the transaction of a caller that handles it`() {
        val course = course()
        transaction.executeWithoutResult {
            assertThatThrownBy { queries.courseById(UUID.randomUUID()) }.isInstanceOf(MeitrexNotFoundException::class.java)
            jdbc.update("update course.course set title = 'Changed'")
        }
        assertThat(queries.courseById(course.id).title).isEqualTo("Changed")
    }

    @Test
    fun `what every request loads takes one statement each`() {
        val ids = List(5) { course("Course $it").id }
        assertThat(statements { assertThat(queries.membershipsOfUser(lecturer)).hasSize(5) }).isEqualTo(1)
        assertThat(statements { assertThat(queries.coursesByIds(ids)).hasSize(5) }).isEqualTo(1)
    }

    private fun statements(action: () -> Unit): Long {
        val statistics = entityManagerFactory.unwrap(SessionFactory::class.java).statistics
        statistics.isStatisticsEnabled = true
        statistics.clear()
        action()
        return statistics.prepareStatementCount.also { statistics.isStatisticsEnabled = false }
    }

    @Test
    fun `courses nested in chapters are not loaded again`() {
        val course = course()
        repeat(3) { chapter(course.id, "Chapter $it", it + 1) }
        val tester = api.asUser(signedIn(lecturer))
        val nested = "chapters { elements { course { chapters { elements { course { chapters { elements { title } } memberships { userId } } } } } } }"
        val count = statements {
            val response = tester.document("""{ coursesByIds(ids: ["${course.id}"]) { $nested } }""").execute()
            response.path("coursesByIds[0].chapters.elements[*].course.chapters.elements[*].course.chapters.elements[*].title")
                .entityList(String::class.java).hasSize(27)
        }
        assertThat(count).isEqualTo(4) // the course, its chapters, that somebody opened it, its members
    }

    @Test
    fun `chapters of several courses take one statement and stay apart`() {
        val ids = listOf(course("A"), course("B"), course("Empty")).map { it.id }
        chapter(ids[0], "A2", 2)
        chapter(ids[0], "A1", 1)
        chapter(ids[1], "B1", 1)
        val tester = api.asUser(signedIn(lecturer))
        val document = """{ coursesByIds(ids: [${ids.joinToString { "\"$it\"" }}]) { chapters { elements { title } pagination { totalElements } } } }"""
        val count = statements {
            val response = tester.document(document).execute()
            fun titles(i: Int) = response.path("coursesByIds[$i].chapters.elements[*].title").entityList(String::class.java).get()
            assertThat(List(3, ::titles)).containsExactly(listOf("A1", "A2"), listOf("B1"), emptyList())
            response.path("coursesByIds[0].chapters.pagination.totalElements").entity(Int::class.java).isEqualTo(2)
        }
        assertThat(count).describedAs("courses, chapters, and that they were opened").isEqualTo(3)
    }

    @Test
    fun `every mutation of a request returns the state after it`() {
        val course = course()
        fun chapter(title: String) = """createChapter(input: { courseId: "${course.id}", title: "$title", description: "", number: 1,
            startDate: "2025-01-01T00:00:00Z", endDate: "2099-01-01T00:00:00Z" }) { course { chapters { elements { title } } } }"""
        fun member() = """createMembership(input: { userId: "${UUID.randomUUID()}", courseId: "${course.id}", role: STUDENT })
            { course { numberOfCourseMemberships memberships { userId } } }"""
        val response = api.asUser(signedIn(lecturer))
            .document("mutation { a: ${chapter("A")} b: ${chapter("B")} c: ${member()} d: ${member()} }").execute()
        response.path("a.course.chapters.elements").entityList(Any::class.java).hasSize(1)
        response.path("b.course.chapters.elements").entityList(Any::class.java).hasSize(2)
        response.path("c.course.numberOfCourseMemberships").entity(Int::class.java).isEqualTo(2)
        response.path("d.course.numberOfCourseMemberships").entity(Int::class.java).isEqualTo(3)
        response.path("d.course.memberships").entityList(Any::class.java).hasSize(3)
    }

    @Test
    fun `contents of a deleted chapter do not break the others`() {
        val course = course()
        val gone = UUID.randomUUID()
        val contents = listOf(content(course.id, gone), content(course.id, chapter(course.id, "Kept").id))
        others.contents = contents
        val response = api.asUser(testUser()).document(
            """{ contentsByIds(ids: [${contents.joinToString { "\"${it.id}\"" }}]) { metadata { chapter { id title course { title } } } } }""",
        ).execute()
        response.path("contentsByIds[*].metadata.chapter.title").entityList(String::class.java).containsExactly("Deleted chapter", "Kept")
        response.path("contentsByIds[0].metadata.chapter.id").entity(UUID::class.java).isEqualTo(gone)
    }

    @Test
    fun `contents know their course and chapter`() {
        val course = course()
        val chapterIds = listOf(chapter(course.id, "One").id, chapter(course.id, "Two", 2).id)
        val contents = chapterIds.map { content(course.id, it) }
        others.contents = contents
        val response = api.asUser(testUser()).document(
            """{ contentsByIds(ids: [${contents.joinToString { "\"${it.id}\"" }}]) { metadata { course { title } chapter { title } } } }""",
        ).execute()
        response.path("contentsByIds[*].metadata.course.title").entityList(String::class.java).containsExactly("Course", "Course")
        response.path("contentsByIds[*].metadata.chapter.title").entityList(String::class.java).containsExactly("One", "Two")
    }
}
