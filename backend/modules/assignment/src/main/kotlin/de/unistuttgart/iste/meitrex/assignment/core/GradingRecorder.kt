package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.GradeNotifications
import de.unistuttgart.iste.meitrex.contracts.event.NotificationsWithdrawnEvent
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Reports the results of gradings, as progress and to the students. Each report counts as an attempt, so only changed results are reported. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class GradingRecorder(
    private val gradings: AssignmentGradingRepository,
    private val items: AssessmentItems,
    private val contents: ContentApi,
    private val events: DomainEvents,
) {
    /** The gradings of these students by student, created where missing, for the caller to change. */
    fun lock(assessmentId: UUID, studentIds: Set<UUID>): Map<UUID, AssignmentGradingEntity> {
        if (studentIds.isEmpty()) return emptyMap()
        // always in the same order, so that two tutors cannot block each other
        studentIds.sorted().forEach { gradings.createIfMissing(assessmentId, it) }
        gradings.lock(assessmentId, studentIds)
        return gradings.findAllOfStudents(assessmentId, studentIds).associateBy { it.id.studentId }
    }

    /** Ids of those of [assignments] for which the student has a complete result. */
    fun completedBy(studentId: UUID, assignments: Map<UUID, AssignmentEntity>): Set<UUID> {
        if (assignments.isEmpty()) return emptySet()
        return gradings.findAllOfStudent(studentId, assignments.keys).map { it.id.assessmentId to it.total(assignments.getValue(it.id.assessmentId)) }
            .filter { (_, credits) -> credits != null }.map { (id, _) -> id }.toSet()
    }

    fun highestCredits(assessmentId: UUID): Double? = gradings.highestCredits(assessmentId)

    /** Reports the complete ones whose result differs from the one reported last. */
    fun report(assignment: AssignmentEntity, changed: Collection<AssignmentGradingEntity>) {
        if (assignment.isCode) return
        val assessmentItems = lazy { items.idsOf(assignment.assessmentId) }
        for (grading in changed) {
            val progress = grading.progress(assignment, assessmentItems) ?: continue
            val result = progress.fingerprint(assignment)
            if (result == grading.reported) continue
            grading.reported = result
            events.publish(progress)
        }
        tellStudents(assignment, changed)
    }

    /** Of a grading that became complete, of points that are different then, and that a complete one no longer is. */
    private fun tellStudents(assignment: AssignmentEntity, gradings: Collection<AssignmentGradingEntity>) {
        val (graded, changed, withdrawn) = List(3) { mutableListOf<UUID>() }
        for (grading in gradings) {
            val points = grading.pointsFingerprint(assignment)
            if (points == grading.announced) continue
            (if (points == null) withdrawn else if (grading.announced == null) graded else changed) += grading.id.studentId
            grading.announced = points
        }
        if (withdrawn.isNotEmpty()) events.publish(NotificationsWithdrawnEvent(listOf(assignment.assessmentId), withdrawn))
        if (graded.isEmpty() && changed.isEmpty()) return
        val name = contents.contentsByIds(listOf(assignment.assessmentId)).firstOrNull()?.metadata?.name ?: return
        val link = "/courses/${assignment.courseId}/assignment/${assignment.assessmentId}"
        val notifications = GradeNotifications(assignment.courseId, assignment.assessmentId, name, link)
        if (graded.isNotEmpty()) events.publish(notifications.graded(graded))
        if (changed.isNotEmpty()) events.publish(notifications.changed(changed))
    }

    private fun AssignmentGradingEntity.pointsFingerprint(assignment: AssignmentEntity): UUID? =
        total(assignment)?.let { total -> UUID.nameUUIDFromBytes("$total ${itemCredits.filterValues { it != 0.0 }.toSortedMap()}".toByteArray()) }

    /**
     * Runs [change] on the exercises or the required percentage of an assignment the caller has locked, and reports
     * the results it changes. Credits for deleted exercises are dropped.
     */
    fun <T> reportingChanges(assignment: AssignmentEntity, change: () -> T): T {
        val result = change()
        if (assignment.isCode) return result
        val graded = gradings.findAllByAssessment(assignment.assessmentId)
        val left = assignment.gradedItems.keys
        graded.forEach {
            it.itemCredits.keys.retainAll(left)
            if (left.isNotEmpty()) it.achievedCredits = null
        }
        report(assignment, graded)
        return result
    }

    private fun ContentProgressedEvent.fingerprint(assignment: AssignmentEntity): UUID {
        // without exercises, the responses only repeat the result
        val parts = if (assignment.exercises.isEmpty()) emptyList() else responses.map { "${it.itemId} ${it.response}" }.sorted()
        return UUID.nameUUIDFromBytes("$success $correctness $parts".toByteArray())
    }
}
