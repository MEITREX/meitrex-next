package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import org.springframework.stereotype.Component
import java.util.UUID

/** Students work on a set once its stage is open; tutors and above whenever they like. */
@Component
class SetAvailability(private val content: ContentApi) {
    fun availableTo(user: LoggedInUser, sets: Collection<FlashcardSetEntity>): Set<UUID> {
        val (ofStaff, ofStudent) = sets.partition { user.isStaffOf(it) }
        val open = if (ofStudent.isEmpty()) emptyList() else content.contentIdsAvailableTo(user.id, ofStudent.map { it.courseId }.distinct())
        return ofStaff.mapTo(open.toMutableSet()) { it.id }
    }

    fun requireAvailable(set: FlashcardSetEntity, user: LoggedInUser) {
        if (!user.isStaffOf(set) && !content.isAvailableToBeWorkedOn(set.id, user.id)) {
            throw InvalidInputException("This content is not open yet.", "NOT_AVAILABLE")
        }
    }

    private fun LoggedInUser.isStaffOf(set: FlashcardSetEntity) = hasAccessToCourse(set.courseId, UserRoleInCourse.TUTOR)
}
