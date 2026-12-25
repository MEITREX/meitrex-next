package de.unistuttgart.iste.meitrex.contracts.reward

import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import java.util.UUID

/** What the reward module needs to know about the work of students. Implemented by the content module. */
interface LearningProgressApi {
    /**
     * For each of [userIds] the progress on the contents of the course, each log sorted with the newest entry first.
     * Contents a user has not worked on, and users without any progress, may be left out.
     */
    fun progressInCourse(courseId: UUID, userIds: Collection<UUID>): Map<UUID, List<UserProgressData>>
}
