package de.unistuttgart.iste.meitrex.contracts.gamification

import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Section
import java.util.UUID

/**
 * What gamification needs from the content module on top of `ContentApi`: a course as one user sees it. To be implemented
 * by the content module.
 */
interface UserContentApi {
    /** All contents of the course, with `userProgressData`, `isAvailableToBeWorkedOn` and `required` as they are for the user. */
    fun contentsOfCourse(courseId: UUID, userId: UUID): List<Content>

    /** All sections, with the stages' `isAvailableToBeWorkedOn` and `requiredContentsProgress` as they are for the user. */
    fun sectionsOfCourse(courseId: UUID, userId: UUID): List<Section>
}
