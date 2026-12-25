package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import de.unistuttgart.iste.meitrex.generated.dto.CreateExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateSubexerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.Exercise
import de.unistuttgart.iste.meitrex.generated.dto.ExerciseGrading
import de.unistuttgart.iste.meitrex.generated.dto.Grading
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.Subexercise
import de.unistuttgart.iste.meitrex.generated.dto.SubexerciseGrading
import java.util.UUID

fun AssignmentEntity.toDto() = Assignment(
    assessmentId = assessmentId,
    courseId = courseId,
    exercises = exercises.takeUnless { isCode }?.map { it.toDto() },
    date = date,
    totalCredits = totalCredits,
    assignmentType = assignmentType,
    description = description,
    requiredPercentage = requiredPercentage,
)

/** Without the task, its structure and its points. */
fun AssignmentEntity.toLockedDto() =
    toDto().copy(description = null, exercises = if (isCode) null else emptyList(), totalCredits = null, requiredPercentage = null)

fun AssignmentExerciseEntity.toDto() = Exercise(itemId, totalCredits, subexercises.map { it.toDto() }, number, tutorFeedback)

fun AssignmentSubexerciseEntity.toDto() = Subexercise(itemId, totalCredits, number, tutorFeedback)

/** [itemFor] tells the item of a part from the id the client sent for it and its skills. */
fun CreateExerciseInput.toEntity(itemFor: (UUID, ItemInput?) -> UUID) = AssignmentExerciseEntity(itemFor(itemId, item), totalExerciseCredits, number)
    .also { exercise -> exercise.subexercises += subexercises.map { it.toEntity(itemFor) } }

fun CreateSubexerciseInput.toEntity(itemFor: (UUID, ItemInput?) -> UUID) =
    AssignmentSubexerciseEntity(itemFor(itemId, item), totalSubexerciseCredits, number)

/** Follows the exercises [assignment] has now. */
fun AssignmentGradingEntity.toDto(assignment: AssignmentEntity): Grading {
    val studentId = id.studentId
    return Grading(
        assessmentId = id.assessmentId,
        studentId = studentId,
        date = date,
        achievedCredits = total(assignment),
        exerciseGradings = assignment.exercises.mapNotNull { exercise ->
            credits(exercise)?.let { credits ->
                ExerciseGrading(
                    exercise.itemId, studentId, credits,
                    exercise.subexercises.mapNotNull { sub -> itemCredits[sub.itemId]?.let { SubexerciseGrading(sub.itemId, studentId, it) } },
                )
            }
        },
    )
}

/** Null as long as not everything is graded. */
fun AssignmentGradingEntity.total(assignment: AssignmentEntity): Double? =
    if (assignment.exercises.isEmpty()) achievedCredits
    else assignment.gradedItems.keys.map { itemCredits[it] ?: return null }.credits()

/** What the student has on [exercise] so far; null if nothing of it is graded. */
private fun AssignmentGradingEntity.credits(exercise: AssignmentExerciseEntity): Double? =
    if (exercise.subexercises.isEmpty()) itemCredits[exercise.itemId]
    else exercise.subexercises.mapNotNull { itemCredits[it.itemId] }.ifEmpty { null }?.credits()

/** The sum without the noise of adding up fractions, so that it does not depend on the order. */
fun List<Double>.credits() = Math.round(sum() * 10_000) / 10_000.0

/**
 * The progress of a student with this grading, null as long as it is incomplete. An assignment without exercises is
 * answered as a whole: each of its [assessmentItems] gets the overall result.
 */
fun AssignmentGradingEntity.progress(assignment: AssignmentEntity, assessmentItems: Lazy<List<UUID>>): ContentProgressedEvent? {
    val credits = total(assignment) ?: return null
    val correctness = share(credits, assignment.totalCredits)
    fun response(itemId: UUID, credits: Double?, total: Double) = credits?.let { ContentProgressedEvent.Response(itemId, share(it, total).toFloat()) }
    return ContentProgressedEvent(
        userId = id.studentId,
        contentId = assignment.assessmentId,
        success = credits + 1e-6 >= assignment.passingShare * assignment.totalCredits,
        correctness = correctness,
        responses = if (assignment.exercises.isEmpty()) assessmentItems.value.map { ContentProgressedEvent.Response(it, correctness.toFloat()) }
        else assignment.exercises.flatMap { exercise ->
            listOfNotNull(response(exercise.itemId, credits(exercise), exercise.totalCredits)) +
                exercise.subexercises.mapNotNull { response(it.itemId, itemCredits[it.itemId], it.totalCredits) }
        },
        contentType = ContentProgressedEvent.ContentType.ASSIGNMENT,
    )
}

/** Between 0 and 1, also if the total has been lowered below what was achieved. */
fun share(achieved: Double, total: Double) = if (total <= 0) 1.0 else (achieved / total).coerceIn(0.0, 1.0)
