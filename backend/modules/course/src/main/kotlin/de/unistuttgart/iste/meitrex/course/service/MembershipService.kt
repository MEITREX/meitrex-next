package de.unistuttgart.iste.meitrex.course.service

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.course.SELF_ENROLLMENT
import de.unistuttgart.iste.meitrex.course.persistence.CourseRepository
import de.unistuttgart.iste.meitrex.course.persistence.MembershipEntity
import de.unistuttgart.iste.meitrex.course.persistence.MembershipId
import de.unistuttgart.iste.meitrex.course.persistence.MembershipRepository
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembershipInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.error.ResourceAlreadyExistsException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.data.repository.findByIdOrNull
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.sql.Types
import java.util.UUID

@Service
@Transactional
class MembershipService(
    private val memberships: MembershipRepository,
    private val courses: CourseRepository,
    private val settings: SettingsService,
    private val events: DomainEvents,
    private val jdbc: JdbcClient,
    private val formerMembers: FormerMembers,
) {
    /** A member who joins again keeps the membership and the role. */
    fun join(courseId: UUID, user: LoggedInUser): CourseMembership {
        memberships.findByIdOrNull(MembershipId(user.id, courseId))?.let {
            it.addedAs = null
            return it.toDto()
        }
        val course = courses.getOrThrow(courseId)
        if (!user.isSuperUser) {
            if (!course.published) throw MeitrexNotFoundException("Course", courseId)
            if (!settings.get(SELF_ENROLLMENT, courseId)) throw FeatureDisabledException("Joining this course yourself")
        }
        add(user.id, courseId, UserRoleInCourse.STUDENT)
        return get(user.id, courseId)
    }

    fun create(input: CourseMembershipInput): CourseMembership {
        courses.getOrThrow(input.courseId)
        if (!add(input.userId, input.courseId, input.role, addedAs = input.userId.toString())) {
            throw ResourceAlreadyExistsException("The user is already a member of the course.")
        }
        return get(input.userId, input.courseId)
    }

    /**
     * Adds [people], given with what an administrator typed for them. Returns new memberships and those that existed before
     * and stay as they are, both in the order of [people].
     */
    fun addAll(courseId: UUID, people: Map<UUID, String>, role: UserRoleInCourse): Pair<List<CourseMembership>, List<CourseMembership>> {
        courses.getOrThrow(courseId)
        val userIds = people.keys.toList()
        if (userIds.isEmpty()) return Pair(emptyList(), emptyList())
        // always in the same order, so that two lists added at once cannot block each other
        val new = jdbc.sql(
            """insert into course.membership (user_id, course_id, role, added_as)
               select id, :courseId, :role, entry from unnest(:userIds::uuid[], :entries) person (id, entry) order by id
               on conflict do nothing returning user_id""",
        ).param("courseId", courseId).param("role", role.name).param("userIds", userIds.toSqlArray())
            .param("entries", people.values.toTypedArray(), Types.ARRAY)
            .query(UUID::class.java).set().filterNotNull().toSet()
        formerMembers.forget(new, courseId)
        new.forEach { events.publish(UserCourseMembershipChangedEvent(it, courseId, previousRole = null, newRole = role)) }
        val byUser = memberships.findByCourseAndUsers(courseId, userIds).associateBy { it.id.userId }
        return userIds.mapNotNull { byUser[it]?.toDto() }.partition { it.userId in new }
    }

    fun update(input: CourseMembershipInput): CourseMembership {
        val membership = memberships.getOrThrow(MembershipId(input.userId, input.courseId))
        val previousRole = membership.role
        if (previousRole != input.role) {
            requireOtherAdministrator(membership)
            membership.role = input.role
            events.publish(UserCourseMembershipChangedEvent(input.userId, input.courseId, previousRole, input.role))
        }
        return membership.toDto()
    }

    /** Returns the membership as it was. */
    fun delete(userId: UUID, courseId: UUID): CourseMembership {
        val membership = memberships.getOrThrow(MembershipId(userId, courseId))
        requireOtherAdministrator(membership)
        val deleted = membership.toDto()
        memberships.delete(membership)
        formerMembers.remember(userId, courseId)
        events.publish(UserCourseMembershipChangedEvent(userId, courseId, previousRole = membership.role, newRole = null))
        return deleted
    }

    /** False if the user is a member already; nothing changes then. The course must exist. */
    fun add(userId: UUID, courseId: UUID, role: UserRoleInCourse, addedAs: String? = null): Boolean {
        if (memberships.insertIfAbsent(userId, courseId, role.name, addedAs) == 0) return false
        formerMembers.forget(listOf(userId), courseId)
        events.publish(UserCourseMembershipChangedEvent(userId, courseId, previousRole = null, newRole = role))
        return true
    }

    /** From now on those who teach the courses see the real name of the user. */
    fun noteOpened(userId: UUID, courseIds: Collection<UUID>) {
        memberships.noteOpened(userId, courseIds)
    }

    /** Nobody but a superuser could manage a course without administrators. */
    private fun requireOtherAdministrator(leaving: MembershipEntity) {
        if (leaving.role != UserRoleInCourse.ADMINISTRATOR) return
        if (memberships.lockAdministrators(leaving.id.courseId).all { it.id == leaving.id }) {
            throw InvalidInputException("A course needs at least one administrator.", "LAST_ADMINISTRATOR")
        }
    }

    private fun get(userId: UUID, courseId: UUID) = memberships.getOrThrow(MembershipId(userId, courseId)).toDto()
}
