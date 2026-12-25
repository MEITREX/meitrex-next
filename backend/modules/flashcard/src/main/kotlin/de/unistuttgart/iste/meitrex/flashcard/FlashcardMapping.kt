package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.generated.dto.Flashcard
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardProgressData
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSet
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSide
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSideInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.util.plainText

fun FlashcardSetEntity.toDto(withCards: Boolean) =
    FlashcardSet(id, courseId, if (withCards) flashcards.map { it.toDto() } else emptyList())

/** The progress is a placeholder: [FlashcardController.userProgressData] loads it for all cards of an answer at once. */
fun FlashcardEntity.toDto() = Flashcard(
    itemId = id,
    sides = sides.list.map { FlashcardSide(text = it.text, label = it.label, isQuestion = it.question, isAnswer = it.answer) },
    userProgressData = FlashcardProgressData(),
)

fun FlashcardProgressEntity.toDto() = FlashcardProgressData(lastLearned, learningInterval, nextLearn)

fun List<FlashcardSideInput>.toSides(): Sides {
    if (size < 2) throw InvalidInputException("Flashcards must have at least two sides")
    if (any { !it.isQuestion && !it.isAnswer }) throw InvalidInputException("Flashcard side must be at least a question or an answer")
    if (none { it.isQuestion } || none { it.isAnswer }) {
        throw InvalidInputException("Flashcards must have at least one Question Side and one Answer Side")
    }
    return Sides(map { Side(it.label, it.text, it.isQuestion, it.isAnswer) })
}

/**
 * For search results: the front of the card without its backs. Where every question is an answer as well, only the
 * first side is shown, because two sides together would give each other away.
 */
fun Sides.publicText(): String {
    val fronts = list.filter { it.question && !it.answer }.ifEmpty { listOf(list.first { it.question }) }
    return fronts.joinToString("\n\n", prefix = "Flashcard\n\n") { "${it.label}: ${plainText(it.text)}" }
}
