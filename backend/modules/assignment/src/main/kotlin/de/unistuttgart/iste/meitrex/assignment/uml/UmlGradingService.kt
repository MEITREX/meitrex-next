package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.UML_AUTO_POINTS_PROVISIONAL
import de.unistuttgart.iste.meitrex.assignment.core.share
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.GradeNotifications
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
        val old = solution.feedback
        store(solution, exercise, feedback)
        // a tutor may have asked for the evaluation once more
        if (feedback.provisional) {
            if (old?.points != feedback.points) notify(solution, exercise, "Provisional points", "The points count once a tutor has confirmed them.")
        } else if (old == null || old.provisional) {
            notify(solution, exercise, "Graded")
        } else if (old.points != feedback.points) {
            notify(solution, exercise, "Points changed")
        }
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
        when {
            old == null -> notify(solution, exercise, "Graded")
            old.points != points -> notify(solution, exercise, "Points changed")
            old.tutorId == null -> notify(solution, exercise, "Points confirmed")
            old.comment != comment -> notify(solution, exercise, "New feedback")
        }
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
        val solution = solutions.getOrThrow(solutionId)
        notify(
            solution, exercises.getOrThrow(solution.submission.exerciseId), "Evaluation failed",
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

    /** The newest one about an attempt counts. The link opens it, because the student may have started another one. */
    private fun notify(solution: UmlSolutionEntity, exercise: UmlExerciseEntity, news: String, message: String = "") {
        val name = contents.contentsByIds(listOf(exercise.assessmentId)).firstOrNull()?.metadata?.name ?: return
        val link = "/courses/${exercise.courseId}/uml/${exercise.assessmentId}?attempt=${solution.id}"
        events.publish(
            GradeNotifications(exercise.courseId, exercise.assessmentId, name, link)
                .notification(news, listOf(solution.submission.studentId), message, mergeKey = solution.id!!),
        )
    }
}
