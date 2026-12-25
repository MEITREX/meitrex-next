package de.unistuttgart.iste.meitrex.contracts

import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import java.time.OffsetDateTime
import java.util.UUID

/** The user a request runs for. Controllers receive it with `@ContextValue currentUser: LoggedInUser`. */
data class LoggedInUser(
    val id: UUID,
    val userName: String,
    val firstName: String,
    val lastName: String,
    val nickname: String,
    val courseMemberships: List<CourseMembership> = emptyList(),
    val realmRoles: Set<RealmRole> = emptySet(),
) {
    data class CourseMembership(
        val courseId: UUID,
        val role: UserRoleInCourse,
        val published: Boolean,
        val startDate: OffsetDateTime,
        val endDate: OffsetDateTime,
    )

    enum class RealmRole(val keycloakRoleName: String) {
        COURSE_CREATOR("course-creator"),
        SUPER_USER("super-user"),
    }

    val isSuperUser: Boolean get() = RealmRole.SUPER_USER in realmRoles
}

private val UserRoleInCourse.rank: Int
    get() = when (this) {
        UserRoleInCourse.STUDENT -> 1
        UserRoleInCourse.TUTOR -> 2
        UserRoleInCourse.ADMINISTRATOR -> 3
    }

fun UserRoleInCourse.hasAtLeastPermissionsOf(role: UserRoleInCourse): Boolean = rank >= role.rank
