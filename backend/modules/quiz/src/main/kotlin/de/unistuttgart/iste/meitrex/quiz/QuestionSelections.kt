package de.unistuttgart.iste.meitrex.quiz

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Remembers which questions a student got from a RANDOM quiz, so that exactly these are graded. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class QuestionSelections(private val selections: QuestionSelectionRepository) {
    /**
     * The questions of the current round by quiz id. A round begins with the first call after a submission. If a
     * lecturer changes the quiz during a round, the student keeps the questions that are still there.
     */
    fun draw(quizzes: List<QuizEntity>, userId: UUID): Map<UUID, List<QuestionEntity>> {
        if (quizzes.isEmpty()) return emptyMap()
        val quizById = quizzes.associateBy { it.id }
        selections.createMissing(quizById.keys, userId)
        return selections.findLocked(quizById.keys, userId).associate { selection ->
            val quiz = quizById.getValue(selection.id.quizId)
            val kept = quiz.questionsIn(selection)
            val round = (kept + (quiz.questions - kept.toSet()).shuffled()).take(quiz.questionsPerRound)
            selection.questionIds = round.map { it.id }
            quiz.id to round
        }
    }

    /** Ends the round and returns its questions; empty if none has begun. Of two simultaneous calls, one gets them. */
    fun take(quiz: QuizEntity, userId: UUID): List<QuestionEntity> {
        val selection = selections.findLocked(listOf(quiz.id), userId).singleOrNull() ?: return emptyList()
        selections.delete(selection)
        return quiz.questionsIn(selection)
    }

    /** Whether the question belongs to the current round. Does not begin one. */
    fun contains(quiz: QuizEntity, questionId: UUID, userId: UUID): Boolean =
        selections.findById(QuizAndUser(quiz.id, userId)).orElse(null)?.questionIds.orEmpty().contains(questionId)

    private fun QuizEntity.questionsIn(selection: QuestionSelectionEntity): List<QuestionEntity> {
        val byId = questions.associateBy { it.id }
        return selection.questionIds.mapNotNull { byId[it] }
    }
}
