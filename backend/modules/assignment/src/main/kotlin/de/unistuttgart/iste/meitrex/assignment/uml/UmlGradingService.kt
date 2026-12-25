package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.UML_AUTO_POINTS_PROVISIONAL
import de.unistuttgart.iste.meitrex.assignment.core.share
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Stores feedback, whoever gives it, and tells the student and the content module. */
@Service
@Transactional
class UmlGradingService(
    private val solutions: UmlSolutionRepository,
    private val exercises: UmlExerciseRepository,
    private val queue: UmlEvaluationQueue,
    private val events: DomainEvents,
    private val contents: ContentApi,
    private val settings: SettingsService,
) {
    /** The caller has locked the submission. What a tutor has graded stays. */
    fun applyEvaluation(solutionId: UUID, evaluation: UmlEvaluation) {
        val solution = solutions.getOrThrow(solutionId)
        if (solution.feedback?.tutorId != null) return
        val exercise = exercises.getOrThrow(solution.submission.exerciseId)
        val feedback = UmlFeedbackData(
            UUID.randomUUID(), evaluation.commentHtml, evaluation.points,
            tutorId = null,
            modelDifferences = evaluation.modelDifferences,
            provisional = settings.get(UML_AUTO_POINTS_PROVISIONAL, exercise.courseId),
            withheldComment = evaluation.withheld?.commentHtml,
            withheldReason = evaluation.withheld?.reason,
        )
        store(solution, exercise, feedback)
        if (feedback.provisional) notify(solution.submission, exercise, "Provisional points for your UML exercise", "The points count once a tutor has confirmed them.")
        else notifyGraded(solution.submission, exercise)
    }

    /** The caller has locked the submission. */
    fun applyTutorGrading(solution: UmlSolutionEntity, points: Int, comment: String, tutorId: UUID) {
        queue.settle(solution.id!!)
        val exercise = exercises.getOrThrow(solution.submission.exerciseId)
        // what tutors have seen of the evaluation stays for them
        val old = solution.feedback
        store(
            solution, exercise,
            UmlFeedbackData(
                UUID.randomUUID(), comment, points, tutorId, old?.modelDifferences,
                withheldComment = old?.withheldComment, withheldReason = old?.withheldReason,
            ),
        )
        val changed = old == null || old.provisional || old.points != points || old.comment != comment
        if (changed) notifyGraded(solution.submission, exercise)
    }

    /** Runs [change] on the points or the required percentage and reports progress of those whose result it changes. */
    fun reportingChanges(exercise: UmlExerciseEntity, change: () -> Unit) {
        val pointsOf = solutions.findAllByExercise(exercise.id!!).filter { it.feedback?.provisional == false }
            .associate { it.submission.studentId to it.feedback!!.points } // the latest attempt comes last
        fun results() = pointsOf.map { (studentId, points) -> exercise.progress(studentId, points) }
        val before = results()
        change()
        results().zip(before) { now, old -> if (now.copy(eventId = old.eventId) != old) events.publish(now) }
    }

    private fun UmlExerciseEntity.progress(studentId: UUID, points: Int) = ContentProgressedEvent(
        userId = studentId,
        contentId = assessmentId,
        success = points >= requiredPercentage * totalPoints,
        correctness = share(points.toDouble(), totalPoints.toDouble()),
        contentType = ContentProgressedEvent.ContentType.ASSIGNMENT,
    )

    fun notifyFailure(solutionId: UUID) {
        val submission = solutions.getOrThrow(solutionId).submission
        notify(
            submission, exercises.getOrThrow(submission.exerciseId), "UML evaluation failed",
            "Your diagram could not be evaluated. Try again, or ask a tutor.",
        )
    }

    private fun store(solution: UmlSolutionEntity, exercise: UmlExerciseEntity, feedback: UmlFeedbackData) {
        val counted = solution.feedback?.takeUnless { it.provisional }?.points
        solution.feedback = feedback
        // feedback on an attempt that was followed by another one is only shown
        val superseded = solutions.existsBySubmissionAndSubmittedAtAfter(solution.submission, solution.submittedAt!!)
        if (!feedback.provisional && feedback.points != counted && !superseded) {
            events.publish(exercise.progress(solution.submission.studentId, feedback.points))
        }
    }

    private fun notifyGraded(submission: UmlSubmissionEntity, exercise: UmlExerciseEntity) =
        notify(submission, exercise, "UML exercise graded", "Your points and the feedback are available now.")

    private fun notify(submission: UmlSubmissionEntity, exercise: UmlExerciseEntity, title: String, message: String) = events.publish(
        NotificationEvent(
            courseId = exercise.courseId,
            userIds = listOf(submission.studentId),
            serverSource = ServerSource.COURSE,
            title = title + contents.contentsByIds(listOf(exercise.assessmentId)).firstOrNull()?.let { ": ${it.metadata.name}" }.orEmpty(),
            link = "/courses/${exercise.courseId}/uml/${exercise.assessmentId}",
            message = message,
        ),
    )
}
