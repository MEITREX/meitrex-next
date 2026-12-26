package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.quiz.QuestionWithSolution
import de.unistuttgart.iste.meitrex.contracts.quiz.QuizApi
import de.unistuttgart.iste.meitrex.generated.dto.QuestionCorrection
import de.unistuttgart.iste.meitrex.generated.dto.QuestionPoolingMode
import de.unistuttgart.iste.meitrex.generated.dto.QuizCompletedInput
import de.unistuttgart.iste.meitrex.generated.dto.QuizCompletionFeedback
import de.unistuttgart.iste.meitrex.generated.dto.QuizCorrection
import de.unistuttgart.iste.meitrex.generated.dto.SubmitQuizAnswersInput
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.LimitReachedException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import java.time.OffsetDateTime
import java.util.UUID
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class QuizCompletionService(
    private val quizzes: QuizRepository,
    private val results: QuestionResultRepository,
    private val selections: QuestionSelections,
    private val content: ContentApi,
    private val settings: SettingsService,
    private val events: DomainEvents,
    private val jdbc: JdbcTemplate,
) : QuizApi {
    private class Result(val question: QuestionEntity, val correct: Boolean, val usedHint: Boolean)

    /** Records a result the client has judged itself. Students can fake it, so it only replaces server-side correction where that is off. */
    fun logResult(input: QuizCompletedInput, user: LoggedInUser): QuizCompletionFeedback {
        val quiz = quizFor(input.quizId, user)
        val allowed = user.isStaffOf(quiz.courseId) ||
            !settings.get(SERVER_SIDE_CORRECTION, quiz.courseId) && settings.get(CLIENT_REPORTED_RESULTS, quiz.courseId)
        if (!allowed) throw FeatureDisabledException("Reporting quiz results without the answers")
        return record(quiz, input.completedQuestions.map { Result(quiz.question(it.questionId), it.correct, it.usedHint) }, user)
    }

    fun correct(input: SubmitQuizAnswersInput, user: LoggedInUser): QuizCorrection {
        val quiz = quizFor(input.quizId, user)
        val corrected = input.answers.map { answer ->
            val question = quiz.question(answer.questionId)
            Result(question, question.body.isCorrect(answer), answer.usedHint)
        }
        val showSolutions = settings.get(SHOW_SOLUTIONS, quiz.courseId)
        return QuizCorrection(
            feedback = record(quiz, corrected, user),
            questions = corrected.map { result ->
                QuestionCorrection(
                    questionId = result.question.id,
                    correct = result.correct,
                    solution = if (showSolutions) result.question.toDto(withSolution = true) else null,
                )
            },
        )
    }

    override fun questionWithSolution(questionId: UUID, user: LoggedInUser): QuestionWithSolution {
        val quiz = quizzes.findByQuestion(questionId) ?: throw MeitrexNotFoundException("Question", questionId)
        requireOpen(quiz, user)
        requireValid(!isDrawn(quiz, user) || selections.contains(quiz, questionId, user.id), "QUESTION_NOT_SELECTED") {
            "This question was not selected for you"
        }
        return QuestionWithSolution(quiz.courseId, quiz.question(questionId).toDto(withSolution = true))
    }

    private fun quizFor(quizId: UUID, user: LoggedInUser): QuizEntity = quizzes.getOrThrow(quizId).also { requireOpen(it, user) }

    private fun requireOpen(quiz: QuizEntity, user: LoggedInUser) {
        user.requireAccessToCourse(quiz.courseId)
        if (!user.isStaffOf(quiz.courseId) && !content.isAvailableToBeWorkedOn(quiz.id, user.id)) {
            throw InvalidInputException("This content is not open yet.", "NOT_AVAILABLE")
        }
    }

    /** Whether the user gets only some of the questions, see [QuestionSelections]. */
    private fun isDrawn(quiz: QuizEntity, user: LoggedInUser) =
        quiz.questionPoolingMode == QuestionPoolingMode.RANDOM && !user.isStaffOf(quiz.courseId)

    private fun QuizEntity.question(questionId: UUID) =
        questions.find { it.id == questionId } ?: throw questionNotFound("id $questionId", id)

    /** Ends the round of a student in a RANDOM quiz and returns how many questions it had. */
    private fun endRound(quiz: QuizEntity, answered: List<Result>, userId: UUID): Int {
        val drawn = selections.take(quiz, userId)
        requireValid(drawn.isNotEmpty(), "QUESTIONS_NOT_LOADED") { "Load the questions of the quiz before you answer them" }
        requireValid(answered.all { it.question in drawn }, "QUESTION_NOT_SELECTED") {
            "A question was answered that was not selected for you"
        }
        return drawn.size
    }

    private fun record(quiz: QuizEntity, round: List<Result>, user: LoggedInUser): QuizCompletionFeedback {
        requireValid(quiz.questions.isNotEmpty()) { "The quiz has no questions" }
        requireValid(round.distinctBy { it.question.id }.size == round.size) { "A question was answered more than once" }
        val questionCount = if (isDrawn(quiz, user)) endRound(quiz, round, user.id) else quiz.questionsPerRound
        requireValid(round.size <= questionCount) { "More questions were answered than the quiz has" }

        limitRounds(quiz, user.id)

        val now = OffsetDateTime.now()
        results.saveAll(round.map { QuestionResultEntity(it.question.id, user.id, it.correct, it.usedHint, now) })
        if (round.isNotEmpty()) results.deleteOld(user.id, round.map { it.question.id }, KEPT_RESULTS)

        val correctAnswers = round.count { it.correct }
        val feedback = QuizCompletionFeedback(
            success = correctAnswers >= minOf(quiz.requiredCorrectAnswers, questionCount),
            correctness = correctAnswers.toDouble() / questionCount,
            hintsUsed = round.count { it.usedHint },
        )
        events.publish(
            ContentProgressedEvent(
                userId = user.id,
                contentId = quiz.id,
                success = feedback.success,
                correctness = feedback.correctness,
                hintsUsed = feedback.hintsUsed,
                responses = round.map { ContentProgressedEvent.Response(it.question.id, if (it.correct) 1f else 0f) },
                contentType = ContentProgressedEvent.ContentType.QUIZ,
            ),
        )
        return feedback
    }

    /** Far more than anybody practises. Stops scripts, whose rounds would fill the tables of several modules. */
    private fun limitRounds(quiz: QuizEntity, userId: UUID) {
        val rounds = jdbc.queryForObject(
            """insert into quiz.rounds_of_day (quiz_id, user_id) values (?, ?)
               on conflict (quiz_id, user_id) do update set day = current_date,
                   rounds = case when rounds_of_day.day = current_date then rounds_of_day.rounds + 1 else 1 end
               returning rounds""",
            Int::class.java, quiz.id, userId,
        )!!
        if (settings.isReached(SUBMISSIONS_PER_DAY, rounds.toLong() - 1)) {
            throw LimitReachedException("You have submitted this quiz ${settings.get(SUBMISSIONS_PER_DAY)} times today. You can go on tomorrow.")
        }
    }

    private companion object {
        const val KEPT_RESULTS = 20
    }
}
