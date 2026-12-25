package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.generated.dto.CreateAssociationQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateClozeQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateExactAnswerQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateMultipleChoiceQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateNumericQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateSelfAssessmentQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.QuestionPoolingMode
import de.unistuttgart.iste.meitrex.generated.dto.Quiz
import de.unistuttgart.iste.meitrex.generated.dto.QuizOutput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateAssociationQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateClozeQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateExactAnswerQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateMultipleChoiceQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateNumericQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateSelfAssessmentQuestionInput
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID

/** Parent of the fields of `mutateQuiz`. It only exists if the user may administrate the quiz. */
class QuizChange(val assessmentId: UUID) {
    /** The fields repeat the id; another one would bypass the access check. */
    fun checked(assessmentId: UUID): UUID {
        requireValid(assessmentId == this.assessmentId) { "The assessment id must be the one given to mutateQuiz" }
        return assessmentId
    }
}

@Controller
@SchemaMapping(typeName = "QuizMutation")
class QuizChangeController(private val service: QuizService) {
    @SchemaMapping
    fun addMultipleChoiceQuestion(
        change: QuizChange,
        @Argument questionInput: CreateMultipleChoiceQuestionInputWithoutItem,
        @Argument assessmentId: UUID,
        @Argument item: CreateItemInput,
    ): QuizOutput = service.addQuestion(change.checked(assessmentId), item, questionInput.number, questionInput.toBody())

    @SchemaMapping
    fun updateMultipleChoiceQuestion(
        change: QuizChange,
        @Argument questionInput: UpdateMultipleChoiceQuestionInput,
        @Argument assessmentId: UUID,
        @Argument item: ItemInput,
    ): QuizOutput = service.updateQuestion(change.checked(assessmentId), item, questionInput.itemId, questionInput.toBody())

    @SchemaMapping
    fun addClozeQuestion(
        change: QuizChange,
        @Argument questionInput: CreateClozeQuestionInputWithoutItem,
        @Argument assessmentId: UUID,
        @Argument item: CreateItemInput,
    ): QuizOutput = service.addQuestion(change.checked(assessmentId), item, questionInput.number, questionInput.toBody())

    @SchemaMapping
    fun updateClozeQuestion(
        change: QuizChange,
        @Argument questionInput: UpdateClozeQuestionInput,
        @Argument assessmentId: UUID,
        @Argument item: ItemInput,
    ): QuizOutput = service.updateQuestion(change.checked(assessmentId), item, questionInput.itemId, questionInput.toBody())

    @SchemaMapping
    fun addAssociationQuestion(
        change: QuizChange,
        @Argument questionInput: CreateAssociationQuestionInputWithoutItem,
        @Argument assessmentId: UUID,
        @Argument item: CreateItemInput,
    ): QuizOutput = service.addQuestion(change.checked(assessmentId), item, questionInput.number, questionInput.toBody())

    @SchemaMapping
    fun updateAssociationQuestion(
        change: QuizChange,
        @Argument questionInput: UpdateAssociationQuestionInput,
        @Argument assessmentId: UUID,
        @Argument item: ItemInput,
    ): QuizOutput = service.updateQuestion(change.checked(assessmentId), item, questionInput.itemId, questionInput.toBody())

    @SchemaMapping
    fun addExactAnswerQuestion(
        change: QuizChange,
        @Argument questionInput: CreateExactAnswerQuestionInputWithoutItem,
        @Argument assessmentId: UUID,
        @Argument item: CreateItemInput,
    ): QuizOutput = service.addQuestion(change.checked(assessmentId), item, questionInput.number, questionInput.toBody())

    @SchemaMapping
    fun updateExactAnswerQuestion(
        change: QuizChange,
        @Argument questionInput: UpdateExactAnswerQuestionInput,
        @Argument assessmentId: UUID,
        @Argument item: ItemInput,
    ): QuizOutput = service.updateQuestion(change.checked(assessmentId), item, questionInput.itemId, questionInput.toBody())

    @SchemaMapping
    fun addNumericQuestion(
        change: QuizChange,
        @Argument questionInput: CreateNumericQuestionInputWithoutItem,
        @Argument assessmentId: UUID,
        @Argument item: CreateItemInput,
    ): QuizOutput = service.addQuestion(change.checked(assessmentId), item, questionInput.number, questionInput.toBody())

    @SchemaMapping
    fun updateNumericQuestion(
        change: QuizChange,
        @Argument questionInput: UpdateNumericQuestionInput,
        @Argument assessmentId: UUID,
        @Argument item: ItemInput,
    ): QuizOutput = service.updateQuestion(change.checked(assessmentId), item, questionInput.itemId, questionInput.toBody())

    @SchemaMapping
    fun addSelfAssessmentQuestion(
        change: QuizChange,
        @Argument questionInput: CreateSelfAssessmentQuestionInputWithoutItem,
        @Argument assessmentId: UUID,
        @Argument item: CreateItemInput,
    ): QuizOutput = service.addQuestion(change.checked(assessmentId), item, questionInput.number, questionInput.toBody())

    @SchemaMapping
    fun updateSelfAssessmentQuestion(
        change: QuizChange,
        @Argument questionInput: UpdateSelfAssessmentQuestionInput,
        @Argument assessmentId: UUID,
        @Argument item: ItemInput,
    ): QuizOutput = service.updateQuestion(change.checked(assessmentId), item, questionInput.itemId, questionInput.toBody())

    @SchemaMapping
    fun removeQuestion(change: QuizChange, @Argument number: Int): Quiz = service.removeQuestion(change.assessmentId, number)

    @SchemaMapping
    fun switchQuestions(change: QuizChange, @Argument firstNumber: Int, @Argument secondNumber: Int): Quiz =
        service.switchQuestions(change.assessmentId, firstNumber, secondNumber)

    @SchemaMapping
    fun setRequiredCorrectAnswers(change: QuizChange, @Argument requiredCorrectAnswers: Int): Quiz =
        service.change(change.assessmentId) { this.requiredCorrectAnswers = requiredCorrectAnswers }

    @SchemaMapping
    fun setQuestionPoolingMode(change: QuizChange, @Argument questionPoolingMode: QuestionPoolingMode): Quiz =
        service.change(change.assessmentId) { this.questionPoolingMode = questionPoolingMode }

    @SchemaMapping
    fun setNumberOfRandomlySelectedQuestions(change: QuizChange, @Argument numberOfRandomlySelectedQuestions: Int): Quiz =
        service.change(change.assessmentId) { this.numberOfRandomlySelectedQuestions = numberOfRandomlySelectedQuestions }
}
