package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateFlashcardInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateFlashcardSetInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.Flashcard
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardLearnedFeedback
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardOutput
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardProgressData
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSet
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSetAssessment
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.LogFlashcardLearnedInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateFlashcardInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID

@Controller
class FlashcardController(private val service: FlashcardService, private val learning: LearningService) {
    @QueryMapping
    fun flashcardsByIds(@Argument itemIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<Flashcard> =
        service.flashcards(itemIds, currentUser)

    @QueryMapping
    fun findFlashcardSetsByAssessmentIds(@Argument assessmentIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<FlashcardSet?> {
        val sets = service.setsVisibleTo(currentUser, assessmentIds)
        return assessmentIds.map { sets[it] }
    }

    @QueryMapping
    fun dueFlashcardsByCourseId(@Argument courseId: UUID, @ContextValue currentUser: LoggedInUser): List<Flashcard> =
        learning.dueFlashcards(courseId, currentUser)

    @BatchMapping(typeName = "FlashcardSetAssessment")
    fun flashcardSet(
        assessments: List<FlashcardSetAssessment>,
        @ContextValue currentUser: LoggedInUser,
    ): Map<FlashcardSetAssessment, FlashcardSet> {
        val sets = service.setsVisibleTo(currentUser, assessments.map { it.id })
        return assessments.filter { it.id in sets }.associateWith { sets.getValue(it.id) }
    }

    @BatchMapping(typeName = "Flashcard")
    fun userProgressData(flashcards: List<Flashcard>, @ContextValue currentUser: LoggedInUser): Map<Flashcard, FlashcardProgressData> {
        val progress = learning.progressOf(currentUser.id, flashcards.map { it.itemId })
        return flashcards.associateWith { progress.getValue(it.itemId) }
    }

    @MutationMapping
    fun createFlashcardSetAssessment(
        @Argument assessmentInput: CreateAssessmentInput,
        @Argument flashcardSetInput: CreateFlashcardSetInput,
        @ContextValue currentUser: LoggedInUser,
    ): FlashcardSetAssessment = service.create(assessmentInput, flashcardSetInput, currentUser)

    @MutationMapping
    fun deleteFlashcardSet(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): UUID =
        service.delete(assessmentId, currentUser)

    @MutationMapping
    fun logFlashcardLearned(@Argument input: LogFlashcardLearnedInput, @ContextValue currentUser: LoggedInUser): FlashcardLearnedFeedback =
        learning.logLearned(input.flashcardId, input.successful, currentUser)

    @MutationMapping
    fun mutateFlashcardSet(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): FlashcardSetChange {
        service.requireAdministration(assessmentId, currentUser)
        return FlashcardSetChange(assessmentId)
    }
}

/** Parent of the fields of `mutateFlashcardSet`. It only exists if the user may administrate the set. */
class FlashcardSetChange(val assessmentId: UUID) {
    /** The fields repeat the id; another one would bypass the access check. */
    fun checked(assessmentId: UUID): UUID {
        if (assessmentId != this.assessmentId) throw InvalidInputException("The assessment id must be the one given to mutateFlashcardSet")
        return assessmentId
    }
}

@Controller
@SchemaMapping(typeName = "FlashcardSetMutation")
class FlashcardSetChangeController(private val service: FlashcardService) {
    @SchemaMapping
    fun createFlashcard(
        change: FlashcardSetChange,
        @Argument item: CreateItemInput,
        @Argument assessmentId: UUID,
        @Argument flashcardInput: CreateFlashcardInputWithoutItem,
    ) = FlashcardOutput(service.addFlashcard(change.checked(assessmentId), item, flashcardInput.sides))

    @SchemaMapping
    fun updateFlashcard(
        change: FlashcardSetChange,
        @Argument item: ItemInput,
        @Argument assessmentId: UUID,
        @Argument flashcardInput: UpdateFlashcardInput,
    ) = FlashcardOutput(service.updateFlashcard(change.checked(assessmentId), item, flashcardInput.itemId, flashcardInput.sides))

    @SchemaMapping
    fun deleteFlashcard(change: FlashcardSetChange, @Argument id: UUID): UUID = service.deleteFlashcard(change.assessmentId, id)
}
