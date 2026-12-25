package de.unistuttgart.iste.meitrex.notification

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DomainEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.ChapterPayload
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Notification
import de.unistuttgart.iste.meitrex.generated.dto.NotificationData
import de.unistuttgart.iste.meitrex.generated.dto.PaginationInfo
import de.unistuttgart.iste.meitrex.generated.dto.Settings
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.testUser
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.execution.SubscriptionPublisherException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Controller
import reactor.core.Disposable
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** Stands in for the user module, so that the fields added to UserInfo can be read. */
@Controller
class UserInfoStub {
    @QueryMapping
    fun findUserInfos(@Argument ids: List<UUID>) = ids.map { UserInfo(it, "u", "f", "l", "n", emptyList()) }
}

@ModuleTest
class NotificationTest(
    @Autowired val api: GraphQlApi,
    @Autowired val events: DomainEvents,
    @Autowired val settings: SettingsService,
    @Autowired val notifier: Notifier,
    @Autowired val jdbc: JdbcTemplate,
) {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    private val alice = testUser()
    private val bob = testUser()
    private val choices = mutableMapOf<UUID, Notification>()

    @BeforeEach
    fun everyoneWantsEverything() {
        every { users.settings(any()) } answers { firstArg<List<UUID>>().map { Settings(notification = choices[it]) } }
    }

    private fun event(
        vararg to: LoggedInUser,
        source: ServerSource = ServerSource.MEDIA,
        courseId: UUID? = null,
        title: String = "Title",
        link: String? = "/x",
        timestamp: OffsetDateTime = OffsetDateTime.now(),
    ) = NotificationEvent(courseId, to.map { it.id }, source, title, link, "Message", timestamp)

    /** Publishes and waits until the listener is done. */
    private fun publish(event: DomainEvent) {
        events.publish(event)
        await().atMost(Duration.ofSeconds(5)).untilAsserted {
            assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
        }
    }

    private fun notificationsOf(user: LoggedInUser): List<NotificationData> = api.asUser(user)
        .document("""{ notifications(userId: "${user.id}") { id title description href createdAt read } }""").execute()
        .path("notifications").entityList(NotificationData::class.java).get()

    private fun unread(user: LoggedInUser): Int = api.asUser(user).document("""{ countUnread(userId: "${user.id}") }""").execute()
        .path("countUnread").entity(Int::class.java).get()

    private fun change(user: LoggedInUser, mutation: String, arguments: String = ""): Int = api.asUser(user)
        .document("""mutation { $mutation(userId: "${user.id}"$arguments) }""").execute().path(mutation).entity(Int::class.java).get()

    private fun mockCourse(
        vararg members: LoggedInUser,
        published: Boolean = true,
        startsIn: Long = -1,
        endsIn: Long = 1,
        roles: Map<LoggedInUser, UserRoleInCourse> = emptyMap(),
    ): UUID {
        val now = OffsetDateTime.now()
        val course = Course(
            UUID.randomUUID(), "Maths", "", now.plusDays(startsIn), now.plusDays(endsIn), published, numberOfCourseMemberships = 0,
            chapters = ChapterPayload(emptyList(), PaginationInfo(0, 0, 0, 0, false)), memberships = emptyList(),
        )
        every { courses.courseById(course.id) } returns course
        every { courses.membershipsInCourse(course.id) } returns
            members.map { CourseMembership(it.id, course.id, roles[it] ?: UserRoleInCourse.STUDENT, course) }
        return course.id
    }

    @Test
    fun `named users are notified, newest first`() {
        publish(event(alice, bob, title = "Old", timestamp = OffsetDateTime.now().minusDays(1)))
        publish(event(alice, title = "New", link = null))

        assertThat(notificationsOf(alice).map { it.title }).containsExactly("New", "Old")
        assertThat(notificationsOf(alice).map { it.href }).containsExactly("/", "/x")
        assertThat(notificationsOf(bob).map { it.title }).containsExactly("Old")
        assertThat(unread(alice)).isEqualTo(2)
    }

    @Test
    fun `links never lead to another site`() {
        val links = listOf("/courses/1", "https://evil.example", "//evil.example", "/\\evil.example", "/\t/evil.example", "javascript:alert(1)", "courses")
        links.forEach { publish(event(alice, link = it)) }
        assertThat(notificationsOf(alice).map { it.href }).containsExactlyInAnyOrderElementsOf(listOf("/courses/1") + List(6) { "/" })
    }

    @Test
    fun `without named users all members of the course are notified`() {
        val course = mockCourse(alice, bob)
        publish(event(courseId = course))
        assertThat(notificationsOf(alice).single().title).isEqualTo("[Maths] Title")
        assertThat(notificationsOf(bob)).hasSize(1)
    }

    @Test
    fun `students hear nothing of a course that is closed to them, unless they are named`() {
        val roles = mapOf(bob to UserRoleInCourse.TUTOR)
        listOf(
            mockCourse(alice, bob, roles = roles, published = false),
            mockCourse(alice, bob, roles = roles, startsIn = 1, endsIn = 2),
            mockCourse(alice, bob, roles = roles, startsIn = -2, endsIn = -1),
        ).forEach { publish(event(courseId = it)) }
        assertThat(notificationsOf(alice)).isEmpty()
        assertThat(notificationsOf(bob)).hasSize(3)

        publish(event(alice, courseId = mockCourse(alice, startsIn = -2, endsIn = -1)))
        assertThat(notificationsOf(alice)).hasSize(1)
    }

    @Test
    fun `the list is limited, but recent read notifications do not hide unread ones`() {
        fun insert(count: Int, age: String, readAt: String) = jdbc.update(
            """with added as (insert into notification.notification (id, title, description, href, created_at)
                 select gen_random_uuid(), i::text, '', '/', now() - interval '$age' - i * interval '1 second'
                 from generate_series(1, $count) i returning id)
               insert into notification.recipient (user_id, notification_id, read_at) select ?, id, $readAt from added""",
            alice.id,
        )
        insert(150, "1 hour", "now()")
        insert(3, "1 day", "null")
        val few = notificationsOf(alice)
        assertThat(few).hasSize(103)
        assertThat(few.first().title).isEqualTo("1")
        assertThat(few.count { !it.read }).isEqualTo(unread(alice)).isEqualTo(3)

        insert(150, "2 days", "null")
        assertThat(notificationsOf(alice).count { !it.read }).isEqualTo(100)
        assertThat(unread(alice)).isEqualTo(153)
    }

    @Test
    fun `nobody is notified without recipients or about a deleted course`() {
        publish(event())
        publish(event(courseId = mockCourse()))
        val gone = UUID.randomUUID()
        every { courses.courseById(gone) } throws MeitrexNotFoundException("Course", gone)
        publish(event(alice, courseId = gone))
        assertThat(jdbc.queryForObject("select count(*) from notification.notification", Int::class.java)).isZero()
    }

    @Test
    fun `the notifications of a course go with it`() {
        val course = mockCourse(alice)
        publish(event(courseId = course, title = "Gone"))
        publish(event(alice, title = "Kept"))
        publish(CourseChangeEvent(course, CrudOperation.UPDATE))
        assertThat(notificationsOf(alice)).hasSize(2)
        publish(CourseChangeEvent(course, CrudOperation.DELETE))
        assertThat(notificationsOf(alice).map { it.title }).containsExactly("Kept")
        assertThat(unread(alice)).isEqualTo(1)
    }

    @Test
    fun `users choose between lecture and gamification`() {
        choices[alice.id] = Notification(gamification = false, lecture = true)
        choices[bob.id] = Notification(gamification = true, lecture = false)
        publish(event(alice, bob, source = ServerSource.PROGRAMMING, title = "Lecture"))
        publish(event(alice, bob, source = ServerSource.REWARD, title = "Game"))
        assertThat(notificationsOf(alice).map { it.title }).containsExactly("Lecture")
        assertThat(notificationsOf(bob).map { it.title }).containsExactly("Game")
    }

    @Test
    fun `administrators switch sources off`() {
        val course = mockCourse(alice)
        settings.set(SOURCES.key, listOf("QUIZ"), course)
        publish(event(courseId = course, source = ServerSource.MEDIA))
        publish(event(courseId = course, source = ServerSource.QUIZ, title = "Quiz"))
        assertThat(notificationsOf(alice).map { it.title }).containsExactly("[Maths] Quiz")
    }

    @Test
    fun `a repeated delivery does not notify again, two equal events do`() {
        val event = event(alice)
        publish(event)
        change(alice, "markAllRead")
        publish(event)
        assertThat(notificationsOf(alice).single().read).isTrue()

        publish(event(alice, timestamp = event.timestamp))
        assertThat(notificationsOf(alice)).hasSize(2)
    }

    @Test
    fun `reading and deleting affects only the own copy`() {
        publish(event(alice, bob, title = "A"))
        publish(event(alice, title = "B"))
        publish(event(alice, title = "C"))
        val (c, b) = notificationsOf(alice)

        assertThat(change(alice, "markOneRead", """, notificationId: "${c.id}"""")).isEqualTo(1)
        assertThat(notificationsOf(alice).filter { it.read }.map { it.title }).containsExactly("C")
        assertThat(change(alice, "markAllRead")).isEqualTo(2)
        assertThat(unread(alice)).isZero()
        assertThat(change(alice, "deleteOneNotification", """, notificationId: "${b.id}"""")).isEqualTo(1)
        assertThat(change(alice, "deleteOneNotification", """, notificationId: "${b.id}"""")).isZero()
        assertThat(change(bob, "deleteOneNotification", """, notificationId: "${c.id}"""")).isZero()
        assertThat(change(alice, "deleteAllNotifications")).isEqualTo(2)
        assertThat(notificationsOf(alice)).isEmpty()
        assertThat(unread(bob)).isEqualTo(1)
    }

    @Test
    fun `the nightly job removes old notifications and those nobody has any more`() {
        publish(event(alice, title = "Old", timestamp = OffsetDateTime.now().minusDays(366)))
        publish(event(alice, title = "Kept"))
        publish(event(bob, title = "Deleted"))
        change(bob, "deleteAllNotifications")
        notifier.deleteOld()
        assertThat(jdbc.queryForList("select title from notification.notification", String::class.java)).containsExactly("Kept")
    }

    @Test
    fun `nobody reaches the notifications of others`() {
        publish(event(alice))
        val id = notificationsOf(alice).single().id
        val user = """userId: "${alice.id}""""
        listOf(
            "{ notifications($user) { id } }",
            "{ countUnread($user) }",
            """{ findUserInfos(ids: ["${alice.id}"]) { notifications { id } } }""",
            """{ findUserInfos(ids: ["${alice.id}"]) { notificationUnreadCount } }""",
            "mutation { markAllRead($user) }",
            """mutation { markOneRead($user, notificationId: "$id") }""",
            "mutation { deleteAllNotifications($user) }",
            """mutation { deleteOneNotification($user, notificationId: "$id") }""",
        ).forEach { document ->
            api.asUser(superUser()).document(document).execute().errors().satisfy {
                assertThat(it.map { error -> error.extensions["exception"] }).describedAs(document)
                    .containsExactly("MissingGlobalPermissionsException")
            }
        }
        assertThat(unread(alice)).isEqualTo(1)
    }

    @Test
    fun `nobody subscribes to the notifications of others`() {
        val stream = api.asUser(superUser()).document("""subscription { notificationAdded(userId: "${alice.id}") { title } }""")
            .executeSubscription().toFlux()
        assertThatThrownBy { stream.blockFirst(Duration.ofSeconds(5)) }.isInstanceOf(SubscriptionPublisherException::class.java)
    }

    @Test
    fun `the own user info contains the notifications`() {
        publish(event(alice))
        val response = api.asUser(alice)
            .document("""{ findUserInfos(ids: ["${alice.id}"]) { notificationUnreadCount notifications { title } } }""").execute()
        response.path("findUserInfos[0].notificationUnreadCount").entity(Int::class.java).isEqualTo(1)
        response.path("findUserInfos[0].notifications[0].title").entity(String::class.java).isEqualTo("Title")
    }

    @Test
    fun `subscribers receive their notifications live, also after an earlier subscription ended`() {
        subscribe(alice).second.dispose()
        val (first, firstTab) = subscribe(alice)
        val (second, secondTab) = subscribe(alice)
        val (other, otherTab) = subscribe(bob)

        publish(event(alice, title = "One"))
        publish(event(alice, title = "Two"))
        await().atMost(Duration.ofSeconds(10)).untilAsserted {
            assertThat(first).containsExactly("One", "Two")
            assertThat(second).containsExactly("One", "Two")
        }
        assertThat(other).isEmpty()

        firstTab.dispose()
        publish(event(alice, title = "Three"))
        await().atMost(Duration.ofSeconds(10)).untilAsserted { assertThat(second).endsWith("Three") }
        assertThat(first).doesNotContain("Three")
        secondTab.dispose()
        otherTab.dispose()
    }

    private fun subscribe(user: LoggedInUser): Pair<List<String>, Disposable> {
        val received = CopyOnWriteArrayList<String>()
        val subscription = api.asUser(user).document("""subscription { notificationAdded(userId: "${user.id}") { title } }""")
            .executeSubscription().toFlux("notificationAdded.title", String::class.java).subscribe { received += it }
        return received to subscription
    }

    @Test
    fun `the data of a user is deleted, in one course or everywhere`() {
        val course = mockCourse(alice, bob)
        publish(event(courseId = course, title = "Both"))
        publish(event(alice, courseId = course, title = "Alone"))
        publish(event(alice, title = "No course"))
        fun titles(user: LoggedInUser) = notificationsOf(user).map { it.title }

        every { courses.membershipsOfUser(alice.id) } returns listOf(mockk { every { courseId } returns course })
        publish(UserDataDeletionEvent(alice.id, course)) // has joined again
        assertThat(titles(alice)).hasSize(3)

        every { courses.membershipsOfUser(alice.id) } returns emptyList()
        publish(UserDataDeletionEvent(alice.id, course))
        assertThat(titles(alice)).containsExactly("No course")
        repeat(2) { publish(UserDataDeletionEvent(alice.id, null)) }
        assertThat(titles(alice)).isEmpty()
        assertThat(titles(bob)).containsExactly("[Maths] Both")
        assertThat(jdbc.queryForList("select title from notification.notification", String::class.java)).containsExactly("[Maths] Both")
    }
}
