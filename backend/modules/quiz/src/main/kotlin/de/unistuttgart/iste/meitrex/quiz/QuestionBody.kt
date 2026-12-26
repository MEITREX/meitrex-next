package de.unistuttgart.iste.meitrex.quiz

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import de.unistuttgart.iste.meitrex.generated.dto.QuestionAnswerInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.util.plainText
import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter
import java.math.BigDecimal
import java.util.UUID
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue

/** Everything about a question that depends on its type; stored as JSON. Rich text is kept as the client sent it. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes(
    JsonSubTypes.Type(MultipleChoice::class, name = "MULTIPLE_CHOICE"),
    JsonSubTypes.Type(Cloze::class, name = "CLOZE"),
    JsonSubTypes.Type(Association::class, name = "ASSOCIATION"),
    JsonSubTypes.Type(ExactAnswer::class, name = "EXACT_ANSWER"),
    JsonSubTypes.Type(Numeric::class, name = "NUMERIC"),
    JsonSubTypes.Type(SelfAssessment::class, name = "SELF_ASSESSMENT"),
)
sealed interface QuestionBody {
    val hint: Any?

    /** Throws [InvalidInputException] if the question cannot be answered or corrected. */
    fun validate()

    fun isCorrect(answer: QuestionAnswerInput): Boolean

    /** For search results: names the task but contains neither answers nor hints. */
    fun publicText(): String
}

data class MultipleChoice(val text: Any, val answers: List<Answer>, override val hint: Any?) : QuestionBody {
    data class Answer(val id: UUID, val text: Any, val correct: Boolean, val feedback: Any?)

    override fun validate() {
        requireValid(answers.size >= 2) { "A multiple choice question needs at least two answers" }
        requireValid(answers.any { it.correct }) { "At least one answer must be correct" }
    }

    override fun isCorrect(answer: QuestionAnswerInput) =
        answer.selectedAnswerIds.orEmpty().toSet() == answers.filter { it.correct }.map { it.id }.toSet()

    override fun publicText() = "Task: Choose the correct answer(s).\n\nQuestion: ${plainText(text)}"

    /** Answers whose text did not change keep their id, so an edit does not invalidate what students are ticking right now. */
    fun withIdsOf(previous: MultipleChoice): MultipleChoice {
        val known = previous.answers.toMutableList()
        return copy(
            answers = answers.map { answer ->
                val same = known.find { it.text == answer.text }?.also { known -= it }
                if (same == null) answer else answer.copy(id = same.id)
            },
        )
    }
}

data class Cloze(
    val elements: List<Element>,
    val additionalWrongAnswers: List<String>,
    val showBlanksList: Boolean,
    override val hint: Any?,
) : QuestionBody {
    /** Either a [text] or a blank with its [correctAnswer]. */
    data class Element(val text: Any?, val correctAnswer: String?, val feedback: Any?)

    override fun validate() {
        requireValid(elements.any { it.correctAnswer != null }) { "A cloze question must contain at least one blank" }
    }

    override fun isCorrect(answer: QuestionAnswerInput): Boolean {
        val given = answer.blanks.orEmpty().associate { it.elementIndex to it.answer.trim() }
        return elements.withIndex().all { (index, element) -> element.correctAnswer == null || given[index] == element.correctAnswer.trim() }
    }

    override fun publicText() = "Task: Fill in the blanks in the text with the correct terms.\n\n" +
        elements.joinToString(" ") { if (it.correctAnswer == null) plainText(it.text) else "___" }
}

data class Association(val text: Any, val pairs: List<Pair>, override val hint: Any?) : QuestionBody {
    data class Pair(val left: String, val right: String, val feedback: Any?)

    override fun validate() {
        requireValid(pairs.size >= 2) { "An association question needs at least two associations" }
        requireValid(pairs.distinctBy { it.left }.size == pairs.size && pairs.distinctBy { it.right }.size == pairs.size) {
            "Each side of the associations must only contain unique values"
        }
    }

    override fun isCorrect(answer: QuestionAnswerInput) =
        answer.associations.orEmpty().map { it.left to it.right }.toSet() == pairs.map { it.left to it.right }.toSet()

    override fun publicText() = "Task: Associate each item with the correct partner item.\n\nQuestion: ${plainText(text)}"
}

data class ExactAnswer(
    val text: Any,
    val correctAnswers: List<String>,
    val caseSensitive: Boolean,
    val feedback: Any?,
    override val hint: Any?,
) : QuestionBody {
    override fun validate() {
        requireValid(correctAnswers.isNotEmpty()) { "An exact answer question needs at least one correct answer" }
    }

    override fun isCorrect(answer: QuestionAnswerInput): Boolean {
        val given = answer.text?.trim() ?: return false
        return correctAnswers.any { it.trim().equals(given, ignoreCase = !caseSensitive) }
    }

    override fun publicText() = "Task: Answer the question.\n\nQuestion: ${plainText(text)}"
}

data class Numeric(
    val text: Any,
    val correctAnswer: Double,
    val tolerance: Double,
    val feedback: Any?,
    override val hint: Any?,
) : QuestionBody {
    override fun validate() {
        requireValid(tolerance > 0) { "The tolerance must be greater than zero" }
    }

    /** Decimal arithmetic, so that 0.4 is within 0.1 of 0.3. */
    override fun isCorrect(answer: QuestionAnswerInput): Boolean {
        val given = answer.number?.takeIf { it.isFinite() } ?: return false // 1e999 arrives as infinity
        return (BigDecimal.valueOf(given) - BigDecimal.valueOf(correctAnswer)).abs() <= BigDecimal.valueOf(tolerance)
    }

    override fun publicText() = "Task: Find the correct number/value to the question.\n\nQuestion: ${plainText(text)}"
}

data class SelfAssessment(val text: Any, val solutionSuggestion: Any, override val hint: Any?) : QuestionBody {
    override fun validate() = Unit

    override fun isCorrect(answer: QuestionAnswerInput) = answer.selfAssessedCorrect == true

    override fun publicText() = "Task: Find a free-form answer to the question and self-assess its correctness.\n\nQuestion: ${plainText(text)}"
}

internal inline fun requireValid(condition: Boolean, code: String? = null, message: () -> String) {
    if (!condition) throw InvalidInputException(message(), code)
}

@Converter
class QuestionBodyConverter : AttributeConverter<QuestionBody, String> {
    override fun convertToDatabaseColumn(body: QuestionBody): String = json.writeValueAsString(body)
    override fun convertToEntityAttribute(column: String): QuestionBody = json.readValue(column)

    private companion object {
        val json = jacksonObjectMapper()
    }
}
