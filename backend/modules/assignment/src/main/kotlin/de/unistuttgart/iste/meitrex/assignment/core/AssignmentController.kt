package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentCompletedFeedback
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssignmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateSubexerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.Exercise
import de.unistuttgart.iste.meitrex.generated.dto.Grading
import de.unistuttgart.iste.meitrex.generated.dto.GradingInput
import de.unistuttgart.iste.meitrex.generated.dto.LogAssignmentCompletedInput
import de.unistuttgart.iste.meitrex.generated.dto.Subexercise
import de.unistuttgart.iste.meitrex.generated.dto.UpdateAssignmentInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateSubexerciseInput
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID

/** Parent of the nested mutations; exists only for users who may administrate the assignment. */
data class AssignmentUnderChange(val assessmentId: UUID)

@Controller
class AssignmentController(private val service: AssignmentService, private val gradings: AssignmentGradingService) {
    @QueryMapping
    fun findAssignmentsByAssessmentIds(@Argument assessmentIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<Assignment?> =
        service.visibleAssignments(assessmentIds, currentUser)

    @QueryMapping
    fun getGradingsForAssignment(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): List<Grading> =
        gradings.gradings(assessmentId, currentUser)

    @BatchMapping(typeName = "AssignmentAssessment", field = "assignment")
    fun assignment(assessments: List<AssignmentAssessment>, @ContextValue currentUser: LoggedInUser): Map<AssignmentAssessment, Assignment?> =
        assessments.zip(service.visibleAssignments(assessments.map { it.id }, currentUser)).toMap()

    @MutationMapping
    fun createAssignmentAssessment(
        @Argument assessmentInput: CreateAssessmentInput,
        @Argument assignmentInput: CreateAssignmentInput,
        @ContextValue currentUser: LoggedInUser,
    ): AssignmentAssessment = service.createAssessment(assessmentInput, assignmentInput, currentUser)

    @MutationMapping
    fun updateAssignment(@Argument assessmentId: UUID, @Argument input: UpdateAssignmentInput, @ContextValue currentUser: LoggedInUser): Assignment =
        service.update(assessmentId, input, currentUser)

    @MutationMapping
    fun saveGradings(
        @Argument assessmentId: UUID,
        @Argument("gradings") input: List<GradingInput>,
        @ContextValue currentUser: LoggedInUser,
    ): List<Grading> = gradings.save(assessmentId, input, currentUser)

    @MutationMapping
    fun logAssignmentCompleted(@Argument input: LogAssignmentCompletedInput, @ContextValue currentUser: LoggedInUser): AssignmentCompletedFeedback =
        gradings.logCompleted(input, currentUser)

    @MutationMapping
    fun mutateAssignment(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): AssignmentUnderChange {
        service.requireAdministrator(assessmentId, currentUser)
        return AssignmentUnderChange(assessmentId)
    }

    @SchemaMapping(typeName = "AssignmentMutation")
    fun createExercise(assignment: AssignmentUnderChange, @Argument input: CreateExerciseInput): Exercise =
        service.createExercise(assignment.assessmentId, input)

    @SchemaMapping(typeName = "AssignmentMutation")
    fun updateExercise(assignment: AssignmentUnderChange, @Argument input: UpdateExerciseInput): Exercise =
        service.updateExercise(assignment.assessmentId, input)

    @SchemaMapping(typeName = "AssignmentMutation")
    fun deleteExercise(assignment: AssignmentUnderChange, @Argument itemId: UUID): UUID = service.deleteExercise(assignment.assessmentId, itemId)

    @SchemaMapping(typeName = "AssignmentMutation")
    fun createSubexercise(assignment: AssignmentUnderChange, @Argument input: CreateSubexerciseInput): Subexercise =
        service.createSubexercise(assignment.assessmentId, input)

    @SchemaMapping(typeName = "AssignmentMutation")
    fun updateSubexercise(assignment: AssignmentUnderChange, @Argument input: UpdateSubexerciseInput): Subexercise =
        service.updateSubexercise(assignment.assessmentId, input)

    @SchemaMapping(typeName = "AssignmentMutation")
    fun deleteSubexercise(assignment: AssignmentUnderChange, @Argument itemId: UUID): UUID =
        service.deleteSubexercise(assignment.assessmentId, itemId)

    @SchemaMapping(typeName = "AssignmentMutation")
    fun updateExerciseOrder(assignment: AssignmentUnderChange, @Argument itemIds: List<UUID>): Assignment =
        service.reorderExercises(assignment.assessmentId, itemIds)

    @SchemaMapping(typeName = "AssignmentMutation")
    fun updateSubexerciseOrder(assignment: AssignmentUnderChange, @Argument exerciseId: UUID, @Argument itemIds: List<UUID>): Exercise =
        service.reorderSubexercises(assignment.assessmentId, exerciseId, itemIds)
}
