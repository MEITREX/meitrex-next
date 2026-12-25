package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent.TaskInformation
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateFlashcardSetInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.Flashcard
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSet
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSetAssessment
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSideInput
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getAllInOrder
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourses
import de.unistuttgart.iste.meitrex.platform.util.embeddedMediaRecords
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
@Transactional
class FlashcardService(
    private val sets: FlashcardSetRepository,
    private val flashcards: FlashcardRepository,
    private val availability: SetAvailability,
    private val content: ContentApi,
    private val courses: CourseApi,
    private val events: DomainEvents,
) {
    /** Leaves out cards of sets [user] may not work on yet. */
    @Transactional(readOnly = true)
    fun flashcards(ids: List<UUID>, user: LoggedInUser): List<Flashcard> {
        val found = flashcards.getAllInOrder(ids)
        user.requireAccessToCourses(found.map { it.set.courseId })
        val available = availability.availableTo(user, found.map { it.set }.distinct())
        return found.filter { it.set.id in available }.map { it.toDto() }
    }

    /** Sets by id, without those that do not exist or that [user] may not see; without cards if [user] may not work on them yet. */
    @Transactional(readOnly = true)
    fun setsVisibleTo(user: LoggedInUser, ids: Collection<UUID>): Map<UUID, FlashcardSet> {
        val visible = sets.findAllById(ids).filter { user.hasAccessToCourse(it.courseId) }
        val available = availability.availableTo(user, visible)
        return visible.associate { it.id to it.toDto(withCards = it.id in available) }
    }

    fun create(assessmentInput: CreateAssessmentInput, setInput: CreateFlashcardSetInput, user: LoggedInUser): FlashcardSetAssessment {
        if (assessmentInput.metadata.type != ContentType.FLASHCARDS) {
            throw InvalidInputException("The content type of a flashcard set must be FLASHCARDS")
        }
        val items = assessmentInput.items.orEmpty()
        if (items.size > setInput.flashcards.size) throw InvalidInputException("There are more items than flashcards")
        val courseId = courses.courseIdOfChapter(assessmentInput.metadata.chapterId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)

        // items are added one by one, so that each card is linked to its own
        val assessment = content.createAssessment(courseId, assessmentInput.copy(items = null)) as FlashcardSetAssessment
        val set = FlashcardSetEntity(assessment.id, courseId)
        val createdItems = setInput.flashcards.mapIndexed { index, card ->
            val sides = card.sides.toSides()
            val item = content.addItem(set.id, items.getOrNull(index) ?: CreateItemInput(emptyList(), emptyList()))
            set.flashcards += FlashcardEntity(item.id, set, index, sides)
            item
        }
        sets.save(set)
        publishText(set)
        events.publish(
            NotificationEvent(
                courseId = courseId,
                userIds = emptyList(),
                serverSource = ServerSource.FLASHCARD,
                title = "New flashcards: ${assessmentInput.metadata.name}",
                link = "/courses/$courseId/flashcards/${set.id}",
                message = "",
            ),
        )
        return assessment.copy(items = createdItems)
    }

    @Transactional(readOnly = true)
    fun requireAdministration(setId: UUID, user: LoggedInUser) =
        user.requireAccessToCourse(sets.getOrThrow(setId).courseId, UserRoleInCourse.ADMINISTRATOR)

    fun delete(setId: UUID, user: LoggedInUser): UUID {
        requireAdministration(setId, user)
        sets.getOrThrow(setId).flashcards.forEach { events.publish(ItemChangeEvent(it.id, CrudOperation.DELETE)) }
        sets.deleteByIds(listOf(setId))
        content.deleteContent(setId)
        return setId
    }

    @ApplicationModuleListener
    fun onContentDeleted(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) sets.deleteByIds(event.contentIds)
    }

    fun addFlashcard(setId: UUID, item: CreateItemInput, sides: List<FlashcardSideInput>): Flashcard {
        val newSides = sides.toSides()
        val set = locked(setId)
        val position = (set.flashcards.maxOfOrNull { it.position } ?: -1) + 1
        val flashcard = FlashcardEntity(content.addItem(setId, item).id, set, position, newSides)
        set.flashcards += flashcard
        publishText(set)
        return flashcard.toDto()
    }

    fun updateFlashcard(setId: UUID, item: ItemInput, flashcardId: UUID, sides: List<FlashcardSideInput>): Flashcard {
        val newSides = sides.toSides()
        if (item.id != null && item.id != flashcardId) throw InvalidInputException("The item does not belong to the flashcard")
        val set = locked(setId)
        val flashcard = set.flashcard(flashcardId)
        content.updateItem(setId, item.copy(id = flashcardId))
        flashcard.sides = newSides
        publishText(set)
        return flashcard.toDto()
    }

    fun deleteFlashcard(setId: UUID, flashcardId: UUID): UUID {
        val set = locked(setId)
        set.flashcards -= set.flashcard(flashcardId)
        events.publish(ItemChangeEvent(flashcardId, CrudOperation.DELETE))
        publishText(set)
        return flashcardId
    }

    private fun locked(setId: UUID) = sets.findLocked(setId) ?: throw MeitrexNotFoundException("FlashcardSet", setId)

    private fun FlashcardSetEntity.flashcard(flashcardId: UUID) =
        flashcards.find { it.id == flashcardId } ?: throw MeitrexNotFoundException("Flashcard", flashcardId)

    private fun publishText(set: FlashcardSetEntity) = events.publish(
        AssessmentContentMutatedEvent(
            set.courseId,
            set.id,
            AssessmentType.FLASHCARDS,
            set.flashcards.map { TaskInformation(it.id, it.sides.publicText()) },
            embeddedMediaRecords(set.flashcards.flatMap { card -> card.sides.list.map { it.text } }),
        ),
    )
}
