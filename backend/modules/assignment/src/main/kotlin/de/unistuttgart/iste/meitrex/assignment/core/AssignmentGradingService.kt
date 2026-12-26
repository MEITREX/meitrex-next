package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentCompletedFeedback
import de.unistuttgart.iste.meitrex.generated.dto.Grading
import de.unistuttgart.iste.meitrex.generated.dto.GradingInput
import de.unistuttgart.iste.meitrex.generated.dto.ItemGradingInput
import de.unistuttgart.iste.meitrex.generated.dto.LogAssignmentCompletedInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

/** What tutors enter for exercise sheets and physical tests. Code assignments are graded by the programming module. */
@Service
@Transactional
class AssignmentGradingService(
    private val assignments: AssignmentRepository,
    private val gradings: AssignmentGradingRepository,
    private val recorder: GradingRecorder,
    private val courses: CourseApi,
) {
    /** All gradings with any credits for tutors, the own one for students once it is complete. */
    @Transactional(readOnly = true)
    fun gradings(assessmentId: UUID, user: LoggedInUser): List<Grading> {
        val assignment = assignments.getOrThrow(assessmentId)
        user.requireAccessToCourse(assignment.courseId)
        val visible = if (user.hasAccessToCourse(assignment.courseId, UserRoleInCourse.TUTOR)) {
            gradings.findAllByAssessment(assessmentId).filter { assignment.isCode || it.hasCredits }
        } else {
            gradings.findAllOfStudents(assessmentId, listOf(user.id)).filter { assignment.isCode || it.total(assignment) != null }
        }
        return visible.map { it.toDto(assignment) }
    }

    fun save(assessmentId: UUID, input: List<GradingInput>, user: LoggedInUser): List<Grading> {
        val assignment = assignmentToGrade(assessmentId, user)
        return save(assignment, input).map { it.toDto(assignment) }
    }

    fun logCompleted(input: LogAssignmentCompletedInput, user: LoggedInUser): AssignmentCompletedFeedback {
        val assignment = assignmentToGrade(input.assessmentId, user)
        val studentId = input.studentId ?: throw InvalidInputException("Name the student who completed the assignment.")
        val grading = save(assignment, listOf(input.toGrading(studentId, assignment))).single()
        val progress = grading.progress(assignment, lazyOf(emptyList()))!!
        return AssignmentCompletedFeedback(success = progress.success, correctness = progress.correctness)
    }

    private fun assignmentToGrade(assessmentId: UUID, user: LoggedInUser): AssignmentEntity {
        val assignment = assignments.lockForGrading(assessmentId) ?: throw MeitrexNotFoundException("Assignment", assessmentId)
        user.requireAccessToCourse(assignment.courseId, UserRoleInCourse.TUTOR)
        if (assignment.isCode) {
            throw InvalidInputException("This exercise is graded automatically. Change the result in the exercise itself.")
        }
        return assignment
    }

    private fun save(assignment: AssignmentEntity, input: List<GradingInput>): List<AssignmentGradingEntity> {
        if (input.size > MAX_STUDENTS) throw InvalidInputException("At most $MAX_STUDENTS students can be graded at once.")
        val studentIds = input.map { it.studentId }.toSet()
        if (studentIds.size < input.size) throw InvalidInputException("A student is named more than once.")
        val students = courses.membershipsInCourse(assignment.courseId).filter { it.role == UserRoleInCourse.STUDENT }.map { it.userId }.toSet()
        (studentIds - students).firstOrNull()?.let { throw InvalidInputException("$it is not a student of the course.") }
        input.forEach { check(assignment, it) }

        val saved = recorder.lock(assignment.assessmentId, studentIds)
        val changed = input.mapNotNull { grading -> saved.getValue(grading.studentId).takeIf { it.change(assignment, grading) } }
        recorder.report(assignment, changed)
        return input.map { saved.getValue(it.studentId) }
    }

    private fun check(assignment: AssignmentEntity, input: GradingInput) {
        val total = input.achievedCredits
        if (assignment.exercises.isNotEmpty() && total != null) {
            throw InvalidInputException("The points are the sum of the exercises. Grade those.")
        }
        checkCredits(total, assignment.totalCredits, "the assignment")
        if (input.items.distinctBy { it.itemId }.size < input.items.size) throw InvalidInputException("An exercise is named more than once.")
        val graded = assignment.gradedItems
        for (item in input.items) {
            val maximum = graded[item.itemId] ?: throw if (assignment.exercises.any { it.itemId == item.itemId }) {
                InvalidInputException("The points of an exercise with subexercises are the sum of those. Grade the subexercises.")
            } else {
                MeitrexNotFoundException("Exercise", item.itemId)
            }
            checkCredits(item.achievedCredits, maximum, "the exercise")
        }
    }

    private fun checkCredits(credits: Double?, maximum: Double, of: String) {
        if (credits != null && credits !in 0.0..maximum) throw InvalidInputException("Points must be between 0 and $maximum, the total of $of.")
    }

    /** Returns whether anything is different now. */
    private fun AssignmentGradingEntity.change(assignment: AssignmentEntity, input: GradingInput): Boolean {
        val before = achievedCredits to itemCredits.toMap()
        if (assignment.exercises.isEmpty()) achievedCredits = input.achievedCredits
        for (item in input.items) item.achievedCredits?.let { itemCredits[item.itemId] = it } ?: itemCredits.remove(item.itemId)
        val changed = before != achievedCredits to itemCredits.toMap()
        if (changed) date = if (hasCredits) OffsetDateTime.now() else null
        return changed
    }

    /** A removed grading keeps its row, to know which result was reported. */
    private val AssignmentGradingEntity.hasCredits get() = achievedCredits != null || itemCredits.isNotEmpty()

    /** What is left out counts as 0, so the grading is complete. */
    private fun LogAssignmentCompletedInput.toGrading(studentId: UUID, assignment: AssignmentEntity): GradingInput {
        if (assignment.exercises.isEmpty()) return GradingInput(studentId = studentId, achievedCredits = achievedCredits, items = emptyList())
        val credits = mutableMapOf<UUID, Double>()
        val completed = completedExercises.filterNotNull()
        for (input in completed) {
            val exercise = assignment.exercises.find { it.itemId == input.itemId } ?: throw MeitrexNotFoundException("Exercise", input.itemId)
            val parts = input.completedSubexercises.filterNotNull()
            parts.find { part -> exercise.subexercises.none { it.itemId == part.itemId } }?.let { throw MeitrexNotFoundException("Subexercise", it.itemId) }
            if (exercise.subexercises.isEmpty()) {
                credits[exercise.itemId] = input.achievedCredits
            } else {
                if (!equal(input.achievedCredits, parts.sumOf { it.achievedCredits })) {
                    throw InvalidInputException("The points of the subexercises do not add up to the points of the exercise.")
                }
                parts.forEach { credits[it.itemId] = it.achievedCredits }
            }
        }
        if (!equal(achievedCredits, completed.sumOf { it.achievedCredits })) {
            throw InvalidInputException("The points of the exercises do not add up to the total points.")
        }
        return GradingInput(studentId = studentId, items = assignment.gradedItems.keys.map { ItemGradingInput(it, credits[it] ?: 0.0) })
    }

    private companion object {
        /** One transaction; an import sends its students in several requests. */
        const val MAX_STUDENTS = 200
    }
}
