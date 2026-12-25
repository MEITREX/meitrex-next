package de.unistuttgart.iste.meitrex.contracts.quiz

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Question
import java.util.UUID

/** Implemented by the quiz module. */
interface QuizApi {
    /**
     * A question that [user] is working on, with its solution, which must not reach the user. Refused unless the user is in
     * the course and, for students, the quiz is open and the question is one of those selected for them.
     */
    fun questionWithSolution(questionId: UUID, user: LoggedInUser): QuestionWithSolution
}

class QuestionWithSolution(val courseId: UUID, val question: Question)
