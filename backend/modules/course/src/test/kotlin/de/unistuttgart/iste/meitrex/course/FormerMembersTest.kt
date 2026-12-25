package de.unistuttgart.iste.meitrex.course

import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.course.service.FormerMembers
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembershipInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.testUser
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class FormerMembersTest : CourseTestBase() {
    @Autowired
    lateinit var formerMembers: FormerMembers

    @Autowired
    lateinit var settings: SettingsService

    @Autowired
    lateinit var events: DomainEvents

    /** Also after each test, because a listener that still runs would get in the way of emptying the tables. */
    @AfterEach
    fun settle() = await().atMost(Duration.ofSeconds(10)).untilAsserted {
        assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
    }

    private fun leave(userId: UUID, courseId: UUID, daysAgo: Int = 0) {
        members.delete(userId, courseId)
        jdbc.update("update course.former_member set left_at = now() - make_interval(days => ?) where user_id = ? and course_id = ?", daysAgo, userId, courseId)
    }

    private fun deleted(): List<UserDataDeletionEvent> {
        published.all.clear()
        formerMembers.deleteDue()
        return published.of<UserDataDeletionEvent>()
    }

    @Test
    fun `what somebody did in a course is deleted some time after leaving, once`() {
        val course = course()
        val (early, late) = addMember(course.id) to addMember(course.id)
        leave(early, course.id, daysAgo = 91)
        leave(late, course.id, daysAgo = 89)
        assertThat(deleted()).containsExactly(UserDataDeletionEvent(early, course.id))
        assertThat(deleted()).isEmpty()
        assertThat(count("former_member")).isEqualTo(1)
    }

    @Test
    fun `every course has its own time, and 0 days end in the next night`() {
        val (patient, strict) = course("Patient") to course("Strict")
        settings.set(KEEP_FORMER_MEMBERS_DAYS.key, 0, strict.id)
        settings.set(KEEP_FORMER_MEMBERS_DAYS.key, 1000, patient.id)
        val user = addMember(patient.id)
        members.create(CourseMembershipInput(user, strict.id, UserRoleInCourse.TUTOR))
        leave(user, patient.id, daysAgo = 999)
        leave(user, strict.id)
        assertThat(deleted()).containsExactly(UserDataDeletionEvent(user, strict.id))
    }

    @Test
    fun `whoever joins again keeps everything, however they come back`() {
        val course = course()
        val people = List(3) { addMember(course.id) }
        people.forEach { leave(it, course.id, daysAgo = 91) }
        members.join(course.id, testUser(people[0]))
        members.create(CourseMembershipInput(people[1], course.id, UserRoleInCourse.STUDENT))
        members.addAll(course.id, listOf(people[2]).associateWith { "$it" }, UserRoleInCourse.STUDENT)
        assertThat(count("former_member")).isZero()
        assertThat(deleted()).isEmpty()

        leave(people[0], course.id) // the time starts anew
        assertThat(deleted()).isEmpty()
        courses.delete(course.id)
        assertThat(count("former_member")).isZero()
    }

    @Test
    fun `many people are deleted in several runs, by several replicas, each once`() {
        val course = course()
        jdbc.update("insert into course.former_member select gen_random_uuid(), ?, now() - interval '91 days' from generate_series(1, 250)", course.id)
        published.all.clear()
        List(2) { CompletableFuture.runAsync { formerMembers.deleteDue() } }.forEach { it.get(20, TimeUnit.SECONDS) }
        formerMembers.deleteDue()
        assertThat(published.of<UserDataDeletionEvent>().map { it.userId }).hasSize(250).doesNotHaveDuplicates()
        assertThat(count("former_member")).isZero()
    }

    @Test
    fun `the data of a user is deleted, even of the only administrator`() {
        val (first, second) = course("First") to course("Second")
        val other = addMember(first.id)
        val former = addMember(second.id)
        leave(former, second.id)
        published.all.clear()

        listOf(lecturer, lecturer, former).forEach { events.publish(UserDataDeletionEvent(it, null)) }
        settle()
        assertThat(count("membership")).isEqualTo(1)
        assertThat(queries.membershipsOfUser(other)).hasSize(1)
        assertThat(count("former_member")).isZero()
        assertThat(published.of<UserCourseMembershipChangedEvent>()).containsExactlyInAnyOrder(
            UserCourseMembershipChangedEvent(lecturer, first.id, UserRoleInCourse.ADMINISTRATOR, null),
            UserCourseMembershipChangedEvent(lecturer, second.id, UserRoleInCourse.ADMINISTRATOR, null),
        )
    }
}
