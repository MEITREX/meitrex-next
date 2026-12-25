package de.unistuttgart.iste.meitrex.content.web

import de.unistuttgart.iste.meitrex.content.service.ContentService
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentSemanticSearchResult
import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import de.unistuttgart.iste.meitrex.generated.dto.AssociationQuestion
import de.unistuttgart.iste.meitrex.generated.dto.ClozeQuestion
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ExactAnswerQuestion
import de.unistuttgart.iste.meitrex.generated.dto.Flashcard
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSet
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MultipleChoiceQuestion
import de.unistuttgart.iste.meitrex.generated.dto.NumericQuestion
import de.unistuttgart.iste.meitrex.generated.dto.Quiz
import de.unistuttgart.iste.meitrex.generated.dto.RewardLogItem
import de.unistuttgart.iste.meitrex.generated.dto.SelfAssessmentQuestion
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevelLogItem
import de.unistuttgart.iste.meitrex.generated.dto.Task
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.stereotype.Controller
import java.util.UUID

/** Links from objects of other modules to their content or item. Contents of courses closed to the user are null. */
@Controller
class LinkFieldsController(private val contents: ContentService) {
    @BatchMapping(field = "content")
    fun contentOfQuiz(quizzes: List<Quiz>, @ContextValue currentUser: LoggedInUser): Map<Quiz, Content> =
        quizzes.withContent(currentUser) { it.assessmentId }

    @BatchMapping(field = "content")
    fun contentOfFlashcardSet(sets: List<FlashcardSet>, @ContextValue currentUser: LoggedInUser): Map<FlashcardSet, Content> =
        sets.withContent(currentUser) { it.assessmentId }

    @BatchMapping(field = "content")
    fun contentOfAssignment(assignments: List<Assignment>, @ContextValue currentUser: LoggedInUser): Map<Assignment, Content> =
        assignments.withContent(currentUser) { it.assessmentId }

    @BatchMapping
    fun assessment(
        results: List<AssessmentSemanticSearchResult>,
        @ContextValue currentUser: LoggedInUser,
    ): Map<AssessmentSemanticSearchResult, Assessment> =
        results.withContent(currentUser) { it.assessmentId }.mapNotNull { (result, content) -> (content as? Assessment)?.let { result to it } }.toMap()

    @BatchMapping(field = "contents")
    fun contentsOfMediaRecord(records: List<MediaRecord>, @ContextValue currentUser: LoggedInUser): List<List<Content?>> =
        records.withContents(currentUser) { it.contentIds }

    @BatchMapping(field = "associatedContents")
    fun contentsOfReward(entries: List<RewardLogItem>, @ContextValue currentUser: LoggedInUser): List<List<Content?>> =
        entries.withContents(currentUser) { it.associatedContentIds }

    @BatchMapping(field = "associatedContents")
    fun contentsOfSkillLevel(entries: List<SkillLevelLogItem>, @ContextValue currentUser: LoggedInUser): List<List<Content?>> {
        val contentOfItem = contents.contentIdsOfItems(entries.map { it.associatedItemId }.distinct())
        return entries.withContents(currentUser) { listOfNotNull(contentOfItem[it.associatedItemId]) }
    }

    @BatchMapping(field = "item")
    fun itemOfFlashcard(flashcards: List<Flashcard>): List<Item> = itemsOf(flashcards.map { it.itemId })

    @BatchMapping(field = "item")
    fun itemOfMultipleChoice(questions: List<MultipleChoiceQuestion>): List<Item> = itemsOf(questions.map { it.itemId })

    @BatchMapping(field = "item")
    fun itemOfCloze(questions: List<ClozeQuestion>): List<Item> = itemsOf(questions.map { it.itemId })

    @BatchMapping(field = "item")
    fun itemOfAssociation(questions: List<AssociationQuestion>): List<Item> = itemsOf(questions.map { it.itemId })

    @BatchMapping(field = "item")
    fun itemOfExactAnswer(questions: List<ExactAnswerQuestion>): List<Item> = itemsOf(questions.map { it.itemId })

    @BatchMapping(field = "item")
    fun itemOfNumeric(questions: List<NumericQuestion>): List<Item> = itemsOf(questions.map { it.itemId })

    @BatchMapping(field = "item")
    fun itemOfSelfAssessment(questions: List<SelfAssessmentQuestion>): List<Item> = itemsOf(questions.map { it.itemId })

    @BatchMapping(field = "item")
    fun itemOfTask(tasks: List<Task>): List<Item> = itemsOf(tasks.map { it.itemId })

    /** A question without its item is still worth showing, so a missing item is an empty one. */
    private fun itemsOf(ids: List<UUID>): List<Item> {
        val byId = contents.itemsByIds(ids.distinct()).associateBy { it.id }
        return ids.map { byId[it] ?: Item(it, emptyList(), emptyList()) }
    }

    private fun visible(ids: List<UUID>, currentUser: LoggedInUser): Map<UUID, Content> =
        contents.find(ids.distinct()).filterNotNull().filter { currentUser.hasAccessToCourse(it.metadata.courseId) }.associateBy { it.id }

    private fun <T : Any> List<T>.withContent(currentUser: LoggedInUser, contentId: (T) -> UUID): Map<T, Content> {
        val visible = visible(map(contentId), currentUser)
        return mapNotNull { source -> visible[contentId(source)]?.let { source to it } }.toMap()
    }

    private fun <T : Any> List<T>.withContents(currentUser: LoggedInUser, contentIds: (T) -> List<UUID>): List<List<Content?>> {
        val visible = visible(flatMap(contentIds), currentUser)
        return map { source -> contentIds(source).map { visible[it] } }
    }
}
