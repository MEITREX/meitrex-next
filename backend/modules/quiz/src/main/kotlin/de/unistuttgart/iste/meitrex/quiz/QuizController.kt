package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateQuizInput
import de.unistuttgart.iste.meitrex.generated.dto.Quiz
import de.unistuttgart.iste.meitrex.generated.dto.QuizAssessment
import de.unistuttgart.iste.meitrex.generated.dto.QuizCompletedInput
import de.unistuttgart.iste.meitrex.generated.dto.QuizCompletionFeedback
import de.unistuttgart.iste.meitrex.generated.dto.QuizCorrection
import de.unistuttgart.iste.meitrex.generated.dto.SubmitQuizAnswersInput
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID

@Controller
class QuizController(private val service: QuizService, private val completion: QuizCompletionService) {
    @QueryMapping
    fun findQuizzesByAssessmentIds(@Argument assessmentIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<Quiz?> {
        val quizzes = service.visibleTo(currentUser, assessmentIds)
        return assessmentIds.map { quizzes[it] }
    }

    @BatchMapping(typeName = "QuizAssessment")
    fun quiz(assessments: List<QuizAssessment>, @ContextValue currentUser: LoggedInUser): Map<QuizAssessment, Quiz> {
        val quizzes = service.visibleTo(currentUser, assessments.map { it.id })
        return assessments.filter { it.id in quizzes }.associateWith { quizzes.getValue(it.id) }
    }

    @SchemaMapping(typeName = "Quiz")
    fun solutionsHidden(quiz: Quiz, @ContextValue currentUser: LoggedInUser): Boolean = service.hidesSolutions(quiz.courseId, currentUser)

    @MutationMapping
    fun createQuizAssessment(
        @Argument assessmentInput: CreateAssessmentInput,
        @Argument quizInput: CreateQuizInput,
        @ContextValue currentUser: LoggedInUser,
    ): QuizAssessment = service.create(assessmentInput, quizInput, currentUser)

    @MutationMapping
    fun mutateQuiz(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): QuizChange {
        service.requireAdministration(assessmentId, currentUser)
        return QuizChange(assessmentId)
    }

    @MutationMapping
    fun deleteQuiz(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): UUID = service.delete(assessmentId, currentUser)

    @MutationMapping
    fun logQuizCompleted(@Argument input: QuizCompletedInput, @ContextValue currentUser: LoggedInUser): QuizCompletionFeedback =
        completion.logResult(input, currentUser)

    @MutationMapping
    fun submitQuizAnswers(@Argument input: SubmitQuizAnswersInput, @ContextValue currentUser: LoggedInUser): QuizCorrection =
        completion.correct(input, currentUser)
}
