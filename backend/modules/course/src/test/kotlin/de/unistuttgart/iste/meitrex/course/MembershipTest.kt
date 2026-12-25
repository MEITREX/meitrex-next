package de.unistuttgart.iste.meitrex.course

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.course.service.MembershipService
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembershipInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateCourseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.testUser
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MembershipTest : CourseTestBase() {
    @Autowired
    lateinit var settings: SettingsService

    @Autowired
    lateinit var memberships: MembershipService

    @BeforeEach
    fun forgetEvents() = published.all.clear()

    private val changes get() = published.of<UserCourseMembershipChangedEvent>()

    private fun join(courseId: UUID) =
        """mutation { joinCourse(courseId: "$courseId") { userId role course { title chapters { elements { title } } } } }"""

    @Test
    fun `a user joins, joins again and leaves`() {
        val course = course()
        chapter(course.id, "First")
        published.all.clear()
        val user = testUser()

        val joined = api.asUser(user).document(join(course.id)).execute()
        joined.path("joinCourse.role").entity(String::class.java).isEqualTo("STUDENT")
        joined.path("joinCourse.course.chapters.elements[0].title").entity(String::class.java).isEqualTo("First")
        api.asUser(user).document(join(course.id)).execute().path("joinCourse.userId").entity(UUID::class.java).isEqualTo(user.id)
        assertThat(changes).containsExactly(UserCourseMembershipChangedEvent(user.id, course.id, null, UserRoleInCourse.STUDENT))

        val leave = """mutation { leaveCourse(courseId: "${course.id}") { role course { title } } }"""
        api.asUser(user).document(leave).execute().path("leaveCourse.role").entity(String::class.java).isEqualTo("STUDENT")
        assertThat(queries.membershipsOfUser(user.id)).isEmpty()
        assertThat(changes.last()).isEqualTo(UserCourseMembershipChangedEvent(user.id, course.id, UserRoleInCourse.STUDENT, null))
        api.asUser(user).document(leave).execute().assertError("MeitrexNotFoundException")
    }

    @Test
    fun `an administrator who joins stays administrator`() {
        val course = course()
        api.asUser(signedIn(lecturer)).document(join(course.id)).execute()
            .path("joinCourse.role").entity(String::class.java).isEqualTo("ADMINISTRATOR")
    }

    @Test
    fun `unpublished courses and courses without self-enrollment cannot be joined`() {
        api.asUser(testUser()).document(join(course(published = false).id)).execute().assertError("MeitrexNotFoundException")
        val closed = course()
        settings.set(SELF_ENROLLMENT.key, false, closed.id)
        api.asUser(testUser()).document(join(closed.id)).execute().assertError("FeatureDisabledException")
        api.asUser(superUser()).document(join(closed.id)).execute().path("joinCourse.role").entity(String::class.java).isEqualTo("STUDENT")
    }

    @Test
    fun `an administrator manages members`() {
        val course = course()
        published.all.clear()
        val tester = api.asUser(signedIn(lecturer))
        val user = UUID.randomUUID()
        fun run(operation: String, role: UserRoleInCourse): GraphQlTester.Response = tester.document(
            """mutation { $operation(input: { userId: "$user", courseId: "${course.id}", role: $role }) { role } }""",
        ).execute()

        run("updateMembership", UserRoleInCourse.TUTOR).assertError("MeitrexNotFoundException")
        run("deleteMembership", UserRoleInCourse.TUTOR).assertError("MeitrexNotFoundException")
        run("createMembership", UserRoleInCourse.STUDENT).path("createMembership.role").entity(String::class.java).isEqualTo("STUDENT")
        run("createMembership", UserRoleInCourse.TUTOR).assertError("ResourceAlreadyExistsException")
        run("updateMembership", UserRoleInCourse.TUTOR).path("updateMembership.role").entity(String::class.java).isEqualTo("TUTOR")
        assertThat(queries.membershipsOfUser(user).single().role).isEqualTo(UserRoleInCourse.TUTOR)
        assertThat(queries.membersAmong(listOf(user, UUID.randomUUID()), listOf(course.id, UUID.randomUUID()))).containsExactly(user)
        assertThat(queries.membersAmong(listOf(user), emptyList())).isEmpty()
        run("deleteMembership", UserRoleInCourse.TUTOR).path("deleteMembership.role").entity(String::class.java).isEqualTo("TUTOR")

        assertThat(changes).containsExactly(
            UserCourseMembershipChangedEvent(user, course.id, null, UserRoleInCourse.STUDENT),
            UserCourseMembershipChangedEvent(user, course.id, UserRoleInCourse.STUDENT, UserRoleInCourse.TUTOR),
            UserCourseMembershipChangedEvent(user, course.id, UserRoleInCourse.TUTOR, null),
        )
    }

    @Test
    fun `somebody without an account cannot become a member`() {
        val course = course()
        val nobody = UUID.randomUUID().also { missing += it }
        api.asUser(signedIn(lecturer)).document(
            """mutation { createMembership(input: { userId: "$nobody", courseId: "${course.id}", role: STUDENT }) { role } }""",
        ).execute().assertError("MeitrexNotFoundException")
        assertThat(queries.membershipsOfUser(nobody)).isEmpty()
    }

    private fun addAll(user: LoggedInUser, courseId: UUID, entries: List<String>, role: UserRoleInCourse = UserRoleInCourse.STUDENT) =
        api.asUser(user).document(
            """mutation(${'$'}users: [String!]!) { addCourseMembers(courseId: "$courseId", users: ${'$'}users, role: $role) {
                 added { userId role course { title } } alreadyMembers { userId role } matches { entry userId foundBy } notFound notFoundHint } }""",
        ).variable("users", entries).execute()

    @Test
    fun `adds a pasted list and says what became of every entry`() {
        val course = course("Pasted")
        val tutor = addMember(course.id, UserRoleInCourse.TUTOR)
        val (anna, ben) = UUID.randomUUID() to UUID.randomUUID()
        accounts += mapOf("anna" to anna, "Anna@example.org" to anna, "tutor" to tutor)
        published.all.clear()

        val result = addAll(signedIn(lecturer), course.id, listOf(" $ben ", "anna", "", "ANNA", "Anna@example.org", "tutor", " Ghost", "ghost"))
        fun strings(path: String) = result.path("addCourseMembers.$path").entityList(String::class.java).get()
        assertThat(strings("added[*].userId")).containsExactly("$ben", "$anna")
        assertThat(strings("added[*].role")).containsOnly("STUDENT")
        assertThat(strings("added[*].course.title")).containsOnly("Pasted")
        assertThat(strings("alreadyMembers[*].userId")).containsExactly("$tutor")
        assertThat(strings("alreadyMembers[*].role")).containsExactly("TUTOR")
        assertThat(strings("notFound")).containsExactly("Ghost")
        assertThat(strings("matches[*].entry")).containsExactly("$ben", "anna", "Anna@example.org", "tutor")
        assertThat(strings("matches[*].foundBy")[2]).isEqualTo("EMAIL_ADDRESS")
        assertThat(result.path("addCourseMembers.notFoundHint").entity(String::class.java).get()).contains("sign in once").doesNotContain("confirmed")
        assertThat(queries.notYetOpenedBy(course.id)).containsEntry(ben, "$ben").containsEntry(anna, "anna").doesNotContainKey(lecturer)
        assertThat(queries.membershipsInCourse(course.id)).hasSize(4)
        assertThat(changes).containsExactlyInAnyOrder(
            UserCourseMembershipChangedEvent(anna, course.id, null, UserRoleInCourse.STUDENT),
            UserCourseMembershipChangedEvent(ben, course.id, null, UserRoleInCourse.STUDENT),
        )

        published.all.clear()
        val again = addAll(signedIn(lecturer), course.id, listOf("anna"))
        again.path("addCourseMembers.added").entityList(Any::class.java).hasSize(0)
        again.path("addCourseMembers.notFoundHint").valueIsNull()
        addAll(signedIn(lecturer), course.id, listOf("ghost@example.org")).path("addCourseMembers.notFoundHint").entity(String::class.java)
            .satisfies { assertThat(it).contains("only found if they are confirmed") }
        assertThat(changes).isEmpty()
    }

    @Test
    fun `people have opened a course once they have read its chapters or joined`() {
        val course = course()
        val (reader, joiner, other) = List(3) { UUID.randomUUID() }
        addAll(signedIn(lecturer), course.id, listOf(reader, joiner, other).map { "$it" })
        fun read(user: UUID, fields: String) = api.asUser(signedIn(user)).document("""{ coursesByIds(ids: ["${course.id}"]) { title $fields } }""").executeAndVerify()

        read(reader, "numberOfCourseMemberships")
        assertThat(queries.notYetOpenedBy(course.id).keys).describedAs("a list of courses shows this").contains(reader)
        read(reader, "chapters { elements { id } }")
        read(lecturer, "chapters { elements { id } } memberships { userId }")
        api.asUser(signedIn(joiner)).document(join(course.id)).executeAndVerify()
        assertThat(queries.notYetOpenedBy(course.id)).isEqualTo(mapOf(other to "$other"))
        assertThat(queries.membershipsInCourse(course.id)).hasSize(4)
    }

    @Test
    fun `adds hundreds of people, but not without limit`() {
        val course = course()
        published.all.clear()
        val people = List(1001) { UUID.randomUUID().toString() }
        addAll(signedIn(lecturer), course.id, people).assertError("InvalidInputException")
        addAll(signedIn(lecturer), course.id, listOf(" ", "")).assertError("InvalidInputException")
        verify(exactly = 0) { users.findUsers(any()) }

        val added = addAll(signedIn(lecturer), course.id, people.take(500)).path("addCourseMembers.added[*].userId").entityList(String::class.java).get()
        assertThat(added).isEqualTo(people.take(500))
        verify(exactly = 1) { users.findUsers(any()) }
        assertThat(changes).hasSize(500)
    }

    @Test
    fun `only administrators of the course learn who has an account`() {
        course()
        val elsewhere = courses.create(CreateCourseInput("Elsewhere", "", now.minusDays(1), now.plusDays(1), true), UUID.randomUUID())
        val callers = listOf(UserRoleInCourse.STUDENT, UserRoleInCourse.TUTOR).map { signedIn(addMember(elsewhere.id, it)) } + signedIn(lecturer) + testUser()
        callers.forEach { addAll(it, elsewhere.id, listOf("anna")).assertError("NoAccessToCourseException") }
        verify(exactly = 0) { users.findUsers(any()) }

        addAll(superUser(), elsewhere.id, listOf("$lecturer"), UserRoleInCourse.TUTOR).path("addCourseMembers.added[0].role")
            .entity(String::class.java).isEqualTo("TUTOR")
        addAll(superUser(), UUID.randomUUID(), listOf("$lecturer")).assertError("MeitrexNotFoundException")
    }

    @Test
    fun `the last administrator can neither leave nor lose the role`() {
        val course = course()
        val leave = """mutation { leaveCourse(courseId: "${course.id}") { role } }"""
        fun update(user: UUID, role: UserRoleInCourse) = api.asUser(signedIn(lecturer)).document(
            """mutation { updateMembership(input: { userId: "$user", courseId: "${course.id}", role: $role }) { role } }""",
        ).execute()

        api.asUser(signedIn(lecturer)).document(leave).execute().assertError("InvalidInputException")
        update(lecturer, UserRoleInCourse.TUTOR).assertError("InvalidInputException")
        assertThat(queries.membershipsOfUser(lecturer).single().role).isEqualTo(UserRoleInCourse.ADMINISTRATOR)

        update(addMember(course.id), UserRoleInCourse.ADMINISTRATOR).path("updateMembership.role").hasValue()
        api.asUser(signedIn(lecturer)).document(leave).execute().path("leaveCourse.role").hasValue()
        assertThat(queries.membershipsOfUser(lecturer)).isEmpty()
    }

    @Test
    fun `two administrators leaving at once keep one`() {
        val course = course()
        val second = addMember(course.id)
        memberships.update(CourseMembershipInput(second, course.id, UserRoleInCourse.ADMINISTRATOR))
        val start = CountDownLatch(1)
        val results = listOf(lecturer, second).map { user ->
            CompletableFuture.supplyAsync { start.await(); runCatching { memberships.delete(user, course.id) }.isSuccess }
        }
        start.countDown()
        assertThat(results.map { it.get(20, TimeUnit.SECONDS) }).containsExactlyInAnyOrder(true, false)
    }

    @Test
    fun `memberships are split into open and closed courses`() {
        val open = course("Open")
        val closed = listOf(
            course("Draft", published = false),
            course("Over", end = now.minusDays(1)),
            course("Future", start = now.plusDays(1)),
        )
        val fields = "{ courseId role course { title } }"
        val response = api.asUser(signedIn(lecturer)).document(
            """{ findUserInfos(ids: ["$lecturer"]) { courseMemberships $fields
                 availableCourseMemberships $fields unavailableCourseMemberships $fields } }""",
        ).execute()

        fun titles(field: String) = response.path("findUserInfos[0].$field[*].course.title").entityList(String::class.java).get()
        assertThat(titles("courseMemberships")).hasSize(4)
        assertThat(titles("availableCourseMemberships")).containsExactly(open.title)
        assertThat(titles("unavailableCourseMemberships")).containsExactlyInAnyOrderElementsOf(closed.map { it.title })
        assertThat(queries.membershipsOfUser(lecturer, available = true).map { it.courseId }).containsExactly(open.id)
    }

    @Test
    fun `memberships of others show only in courses one teaches`() {
        val mine = course("Mine")
        val student = addMember(mine.id)
        val foreign = courses.create(
            CreateCourseInput("Foreign", "", now, now.plusDays(1), true),
            student,
        )
        val document = """{ findUserInfos(ids: ["$student"]) { courseMemberships { courseId } } }"""
        fun seenBy(user: LoggedInUser) = api.asUser(user).document(document).execute()
            .path("findUserInfos[0].courseMemberships[*].courseId").entityList(UUID::class.java).get()

        assertThat(seenBy(signedIn(lecturer))).containsExactly(mine.id)
        assertThat(seenBy(signedIn(addMember(mine.id, UserRoleInCourse.TUTOR)))).containsExactly(mine.id)
        assertThat(seenBy(signedIn(addMember(mine.id)))).isEmpty()
        assertThat(seenBy(testUser())).isEmpty()
        assertThat(seenBy(signedIn(student))).containsExactlyInAnyOrder(mine.id, foreign.id)
        assertThat(seenBy(superUser())).containsExactlyInAnyOrder(mine.id, foreign.id)
    }
}
