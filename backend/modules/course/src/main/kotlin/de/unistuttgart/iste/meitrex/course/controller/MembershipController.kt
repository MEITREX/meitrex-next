package de.unistuttgart.iste.meitrex.course.controller

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.course.service.CourseQueries
import de.unistuttgart.iste.meitrex.course.service.MembershipService
import de.unistuttgart.iste.meitrex.generated.dto.AddedCourseMembers
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembershipInput
import de.unistuttgart.iste.meitrex.generated.dto.MemberMatch
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.security.CURRENT_USER
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.stereotype.Controller
import java.util.UUID

@Controller
class MembershipController(
    private val queries: CourseQueries,
    private val service: MembershipService,
    private val users: UserApi,
) {
    @MutationMapping
    fun joinCourse(@Argument courseId: UUID, @ContextValue currentUser: LoggedInUser, environment: DataFetchingEnvironment): CourseMembership =
        service.join(courseId, currentUser).also {
            environment.graphQlContext.addMembership(currentUser, it.course, it.role)
        }

    @MutationMapping
    fun leaveCourse(@Argument courseId: UUID, @ContextValue currentUser: LoggedInUser): CourseMembership =
        service.delete(currentUser.id, courseId)

    @MutationMapping
    fun createMembership(
        @Argument input: CourseMembershipInput,
        @ContextValue currentUser: LoggedInUser,
    ): CourseMembership {
        currentUser.requireAccessToCourse(input.courseId, UserRoleInCourse.ADMINISTRATOR)
        if (users.findUsers(listOf(input.userId.toString())).isEmpty()) throw MeitrexNotFoundException("User", input.userId)
        return service.create(input)
    }

    @MutationMapping
    fun addCourseMembers(
        @Argument courseId: UUID,
        @Argument("users") entered: List<String>,
        @Argument role: UserRoleInCourse,
        @ContextValue currentUser: LoggedInUser,
    ): AddedCourseMembers {
        currentUser.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        val entries = entered.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (entries.isEmpty()) throw InvalidInputException("Enter at least one user name, e-mail address or user id.")
        if (entries.size > MAX_ENTRIES) throw InvalidInputException("At most $MAX_ENTRIES people can be added at once.")
        val found = users.findUsers(entries)
        val matches = entries.mapNotNull { entry -> found[entry]?.let { MemberMatch(entry, it.id, it.foundBy) } }
        val people = matches.distinctBy { it.userId }.associate { it.userId to it.entry }
        val (added, alreadyMembers) = service.addAll(courseId, people, role)
        val notFound = entries - found.keys
        return AddedCourseMembers(added, alreadyMembers, matches, notFound, hintFor(notFound))
    }

    @MutationMapping
    fun updateMembership(
        @Argument input: CourseMembershipInput,
        @ContextValue currentUser: LoggedInUser,
    ): CourseMembership {
        currentUser.requireAccessToCourse(input.courseId, UserRoleInCourse.ADMINISTRATOR)
        return service.update(input)
    }

    @MutationMapping
    fun deleteMembership(
        @Argument input: CourseMembershipInput,
        @ContextValue currentUser: LoggedInUser,
    ): CourseMembership {
        currentUser.requireAccessToCourse(input.courseId, UserRoleInCourse.ADMINISTRATOR)
        return service.delete(input.userId, input.courseId)
    }

    @BatchMapping
    fun courseMemberships(users: List<UserInfo>, @ContextValue currentUser: LoggedInUser): Map<UserInfo, List<CourseMembership>> =
        membershipsOf(users, currentUser, null)

    @BatchMapping
    fun availableCourseMemberships(users: List<UserInfo>, @ContextValue currentUser: LoggedInUser): Map<UserInfo, List<CourseMembership>> =
        membershipsOf(users, currentUser, true)

    @BatchMapping
    fun unavailableCourseMemberships(users: List<UserInfo>, @ContextValue currentUser: LoggedInUser): Map<UserInfo, List<CourseMembership>> =
        membershipsOf(users, currentUser, false)

    /** Of other users, only the memberships in courses the current user teaches, as with `Course.memberships`. */
    private fun membershipsOf(users: List<UserInfo>, currentUser: LoggedInUser, available: Boolean?): Map<UserInfo, List<CourseMembership>> {
        val byUser = queries.membershipsOfUsers(users.map { it.id }, available)
            .filter { it.userId == currentUser.id || currentUser.hasAccessToCourse(it.courseId, UserRoleInCourse.TUTOR) }
            .groupBy { it.userId }
        return users.associateWith { byUser[it.id].orEmpty() }
    }

    /** Does not say which of the reasons it is: that would tell whose address is in the user directory. */
    private fun hintFor(notFound: List<String>): String? = when {
        notFound.isEmpty() -> null
        notFound.any { '@' in it } -> "$NOT_FOUND_HINT E-mail addresses are only found if they are confirmed in the account; " +
            "if you are sure about an address, enter the user name instead."
        else -> NOT_FOUND_HINT
    }

    private companion object {
        const val MAX_ENTRIES = 1000

        /** Accounts live in Keycloak; those that come from a university directory may be created by the first sign-in. */
        const val NOT_FOUND_HINT = "Check the spelling. People who have never signed in may not have an account yet: " +
            "ask them to sign in once, then add them again."
    }
}

internal fun LoggedInUser.isMemberOf(courseId: UUID) = courseMemberships.any { it.courseId == courseId }

/** Lets the rest of the same request use a membership it has just created, for example to read the chapters. */
internal fun GraphQLContext.addMembership(user: LoggedInUser, course: Course, role: UserRoleInCourse) {
    val membership = LoggedInUser.CourseMembership(course.id, role, course.published, course.startDate, course.endDate)
    put(CURRENT_USER, user.copy(courseMemberships = user.courseMemberships.filter { it.courseId != course.id } + membership))
}
