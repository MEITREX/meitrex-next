package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import org.springframework.stereotype.Component
import java.util.UUID

/** Users see the profiles of those they share a course with. In a course that is closed to a student nobody is visible to them. */
@Component
class ProfileAccess(private val courses: CourseApi) {
    /** Those of [userIds] whose level and items [viewer] may see. */
    fun visibleTo(viewer: LoggedInUser, userIds: Collection<UUID>): Set<UUID> {
        val asked = userIds.toSet()
        val others = asked - viewer.id
        if (viewer.isSuperUser || others.isEmpty()) return asked
        val open = viewer.courseMemberships.map { it.courseId }.filter { viewer.hasAccessToCourse(it) }
        return asked - others + courses.membersAmong(others, open)
    }
}
