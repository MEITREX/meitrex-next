package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.generated.dto.AssociationInput
import de.unistuttgart.iste.meitrex.generated.dto.AssociationQuestion
import de.unistuttgart.iste.meitrex.generated.dto.ClozeBlankElement
import de.unistuttgart.iste.meitrex.generated.dto.ClozeElementInput
import de.unistuttgart.iste.meitrex.generated.dto.ClozeElementType
import de.unistuttgart.iste.meitrex.generated.dto.ClozeQuestion
import de.unistuttgart.iste.meitrex.generated.dto.ClozeTextElement
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssociationInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssociationQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateClozeElementInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateClozeQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateExactAnswerQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateMultipleChoiceQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateNumericQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.CreateSelfAssessmentQuestionInputWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.ExactAnswerQuestion
import de.unistuttgart.iste.meitrex.generated.dto.MultipleChoiceAnswer
import de.unistuttgart.iste.meitrex.generated.dto.MultipleChoiceAnswerInput
import de.unistuttgart.iste.meitrex.generated.dto.MultipleChoiceQuestion
import de.unistuttgart.iste.meitrex.generated.dto.NumericQuestion
import de.unistuttgart.iste.meitrex.generated.dto.Question
import de.unistuttgart.iste.meitrex.generated.dto.QuestionPoolingMode
import de.unistuttgart.iste.meitrex.generated.dto.QuestionType
import de.unistuttgart.iste.meitrex.generated.dto.Quiz
import de.unistuttgart.iste.meitrex.generated.dto.SelfAssessmentQuestion
import de.unistuttgart.iste.meitrex.generated.dto.SingleAssociation
import de.unistuttgart.iste.meitrex.generated.dto.UpdateAssociationQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateClozeQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateExactAnswerQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateMultipleChoiceQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateNumericQuestionInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateSelfAssessmentQuestionInput
import java.util.UUID

/** The quiz as lecturers and tutors see it, with an example of what a RANDOM quiz may select. */
fun QuizEntity.toDto(): Quiz {
    val pool = questionsInOrder.map { it.toDto(withSolution = true) }
    return toDto(pool, if (questionPoolingMode == QuestionPoolingMode.RANDOM) pool.shuffled().take(questionsPerRound) else pool)
}

/** Without the pool: from it, students could pick the easiest questions of a RANDOM quiz. */
fun QuizEntity.toStudentDto(selected: List<QuestionEntity>, withSolutions: Boolean): Quiz =
    toDto(emptyList(), selected.map { it.toDto(withSolutions) })

private fun QuizEntity.toDto(pool: List<Question>, selected: List<Question>) = Quiz(
    assessmentId = id,
    questionPool = pool,
    requiredCorrectAnswers = requiredCorrectAnswers,
    questionPoolingMode = questionPoolingMode,
    numberOfRandomlySelectedQuestions = numberOfRandomlySelectedQuestions,
    selectedQuestions = selected,
    courseId = courseId,
)

/** Without solutions, the fields that give answers away hold the placeholders documented at `Quiz.solutionsHidden`. */
fun QuestionEntity.toDto(withSolution: Boolean): Question = when (val body = body) {
    is MultipleChoice -> MultipleChoiceQuestion(
        text = body.text,
        answers = body.answers
            .map { MultipleChoiceAnswer(it.text, withSolution && it.correct, it.feedback.takeIf { withSolution }, it.id) }
            // authors tend to write the correct answer first
            .let { if (withSolution) it else it.shuffled() },
        numberOfCorrectAnswers = body.answers.count { it.correct },
        itemId = id,
        number = number,
        type = QuestionType.MULTIPLE_CHOICE,
        hint = body.hint,
    )

    is Cloze -> ClozeQuestion(
        clozeElements = body.elements.map { element ->
            when {
                element.correctAnswer == null -> ClozeTextElement(element.text!!)
                withSolution -> ClozeBlankElement(element.correctAnswer, element.feedback)
                else -> ClozeBlankElement("", null)
            }
        },
        additionalWrongAnswers = if (withSolution) body.additionalWrongAnswers else emptyList(),
        allBlanks = if (withSolution || body.showBlanksList) {
            (body.additionalWrongAnswers + body.elements.mapNotNull { it.correctAnswer }).shuffled()
        } else {
            emptyList()
        },
        showBlanksList = body.showBlanksList,
        itemId = id,
        number = number,
        type = QuestionType.CLOZE,
        hint = body.hint,
    )

    is Association -> AssociationQuestion(
        text = body.text,
        correctAssociations = if (withSolution) body.pairs.map { SingleAssociation(it.left, it.right, it.feedback) } else emptyList(),
        leftSide = body.pairs.map { it.left }.shuffled(),
        rightSide = body.pairs.map { it.right }.shuffled(),
        itemId = id,
        number = number,
        type = QuestionType.ASSOCIATION,
        hint = body.hint,
    )

    is ExactAnswer -> ExactAnswerQuestion(
        text = body.text,
        correctAnswers = if (withSolution) body.correctAnswers else emptyList(),
        caseSensitive = body.caseSensitive,
        feedback = body.feedback.takeIf { withSolution },
        itemId = id,
        number = number,
        type = QuestionType.EXACT_ANSWER,
        hint = body.hint,
    )

    is Numeric -> NumericQuestion(
        text = body.text,
        correctAnswer = if (withSolution) body.correctAnswer else 0.0,
        tolerance = if (withSolution) body.tolerance else 0.0,
        feedback = body.feedback.takeIf { withSolution },
        itemId = id,
        number = number,
        type = QuestionType.NUMERIC,
        hint = body.hint,
    )

    is SelfAssessment -> SelfAssessmentQuestion(
        text = body.text,
        solutionSuggestion = body.solutionSuggestion,
        itemId = id,
        number = number,
        type = QuestionType.SELF_ASSESSMENT,
        hint = body.hint,
    )
}

fun CreateMultipleChoiceQuestionInputWithoutItem.toBody() = MultipleChoice(text, answers.map { it.toAnswer() }, hint)
fun UpdateMultipleChoiceQuestionInput.toBody() = MultipleChoice(text, answers.map { it.toAnswer() }, hint)
private fun MultipleChoiceAnswerInput.toAnswer() = MultipleChoice.Answer(UUID.randomUUID(), answerText, correct, feedback)

fun CreateClozeQuestionInputWithoutItem.toBody() =
    Cloze(clozeElements.map { it.toElement() }, additionalWrongAnswers, showBlanksList, hint)

fun UpdateClozeQuestionInput.toBody() = Cloze(clozeElements.map { it.toElement() }, additionalWrongAnswers, showBlanksList, hint)
private fun CreateClozeElementInput.toElement() = clozeElement(type, text, correctAnswer, feedback)
private fun ClozeElementInput.toElement() = clozeElement(type, text, correctAnswer, feedback)

private fun clozeElement(type: ClozeElementType, text: Any?, correctAnswer: String?, feedback: Any?): Cloze.Element {
    when (type) {
        ClozeElementType.BLANK -> {
            requireValid(correctAnswer != null) { "A correct answer is required for blanks of a cloze question" }
            requireValid(text == null) { "Text is not allowed for blanks of a cloze question" }
        }
        ClozeElementType.TEXT -> {
            requireValid(text != null) { "Text is required for text elements of a cloze question" }
            requireValid(correctAnswer == null) { "A correct answer is not allowed for text elements of a cloze question" }
            requireValid(feedback == null) { "Text elements of a cloze question cannot have feedback" }
        }
    }
    return Cloze.Element(text, correctAnswer, feedback)
}

fun CreateAssociationQuestionInputWithoutItem.toBody() = Association(text, correctAssociations.map { it.toPair() }, hint)
fun UpdateAssociationQuestionInput.toBody() = Association(text, correctAssociations.map { it.toPair() }, hint)
private fun CreateAssociationInput.toPair() = Association.Pair(left, right, feedback)
private fun AssociationInput.toPair() = Association.Pair(left, right, feedback)

fun CreateExactAnswerQuestionInputWithoutItem.toBody() = ExactAnswer(text, correctAnswers, caseSensitive, feedback, hint)
fun UpdateExactAnswerQuestionInput.toBody() = ExactAnswer(text, correctAnswers, caseSensitive, feedback, hint)

fun CreateNumericQuestionInputWithoutItem.toBody() = Numeric(text, correctAnswer, tolerance, feedback, hint)
fun UpdateNumericQuestionInput.toBody() = Numeric(text, correctAnswer, tolerance, feedback, hint)

fun CreateSelfAssessmentQuestionInputWithoutItem.toBody() = SelfAssessment(text, solutionSuggestion, hint)
fun UpdateSelfAssessmentQuestionInput.toBody() = SelfAssessment(text, solutionSuggestion, hint)
