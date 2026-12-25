package de.unistuttgart.iste.meitrex.platform.security

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.hasAtLeastPermissionsOf
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MissingGlobalPermissionsException
import de.unistuttgart.iste.meitrex.platform.error.NoAccessToCourseException
import java.time.OffsetDateTime
import java.util.UUID

/** Throws unless the user has one of [roles]; super users always pass. */
fun LoggedInUser.requireGlobalPermission(vararg roles: LoggedInUser.RealmRole) {
    if (!isSuperUser && roles.none { it in realmRoles }) throw MissingGlobalPermissionsException()
}

fun LoggedInUser.requireAccessToCourse(courseId: UUID, minimumRole: UserRoleInCourse = UserRoleInCourse.STUDENT) {
    noAccessReason(courseId, minimumRole)?.let { throw NoAccessToCourseException(courseId, it) }
}

fun LoggedInUser.requireAccessToCourses(courseIds: Iterable<UUID>, minimumRole: UserRoleInCourse = UserRoleInCourse.STUDENT) =
    courseIds.toSet().forEach { requireAccessToCourse(it, minimumRole) }

fun LoggedInUser.hasAccessToCourse(courseId: UUID, minimumRole: UserRoleInCourse = UserRoleInCourse.STUDENT): Boolean =
    noAccessReason(courseId, minimumRole) == null

private fun LoggedInUser.noAccessReason(courseId: UUID, minimumRole: UserRoleInCourse): String? {
    if (isSuperUser) return null
    val membership = courseMemberships.find { it.courseId == courseId } ?: return "User is not a member of the course."
    if (!membership.role.hasAtLeastPermissionsOf(minimumRole)) {
        return "User does not have the required role to access this data of the course."
    }
    if (membership.role.hasAtLeastPermissionsOf(UserRoleInCourse.TUTOR)) return null
    // students only see published courses while they run
    val now = OffsetDateTime.now()
    return when {
        !membership.published -> "Course is not published."
        membership.startDate.isAfter(now) -> "User does not have access to the course because it has not started yet."
        membership.endDate.isBefore(now) -> "User does not have access to the course because it has ended."
        else -> null
    }
}
