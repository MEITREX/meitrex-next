package de.unistuttgart.iste.meitrex.contracts.assignment

import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import java.time.OffsetDateTime
import java.util.UUID

/** Implemented by the assignment module. No call checks permissions: that is up to the caller. */
interface AssignmentApi {
    /** Null if the assessment has no assignment. */
    fun assignment(assessmentId: UUID): Assignment?

    /** Creates a CODE_ASSIGNMENT whose exercise lives in the programming module. Joins the caller's transaction. */
    fun createCodeAssignment(courseId: UUID, assessmentId: UUID, totalCredits: Double, requiredPercentage: Double?): Assignment

    /** Changes what can be earned. The caller brings the gradings to the new scale in the same transaction. */
    fun changeCodeCredits(assessmentId: UUID, totalCredits: Double)

    /** Creates or replaces the grading of a student. Publishes no progress: the caller does. */
    fun upsertCodeGrading(grading: CodeGrading)
}

data class CodeGrading(
    val assessmentId: UUID,
    val studentId: UUID,
    /** Null while there is no result to show. */
    val achievedCredits: Double?,
    val date: OffsetDateTime?,
)
