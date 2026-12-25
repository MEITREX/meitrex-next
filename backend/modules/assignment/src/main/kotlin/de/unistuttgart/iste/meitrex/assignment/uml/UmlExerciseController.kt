package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateUmlExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UmlDiagramInput
import de.unistuttgart.iste.meitrex.generated.dto.UmlStudentSolution
import de.unistuttgart.iste.meitrex.generated.dto.UmlStudentSubmission
import de.unistuttgart.iste.meitrex.generated.dto.UpdateUmlExerciseInput
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID

/** Parent of the nested mutations. Students reach it too, so each of them checks what the user may do. */
data class UmlExerciseUnderChange(val assessmentId: UUID)

@Controller
class UmlExerciseController(private val service: UmlExerciseService) {
    @QueryMapping
    fun getUmlExerciseByAssessmentId(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): VisibleUmlExercise =
        service.exercise(assessmentId, currentUser)

    @SchemaMapping(typeName = "UmlExercise")
    fun studentSubmissions(exercise: VisibleUmlExercise, @ContextValue currentUser: LoggedInUser): List<UmlStudentSubmission> =
        service.submissions(exercise, currentUser)

    @SchemaMapping(typeName = "UmlExercise")
    fun solutionsByStudent(exercise: VisibleUmlExercise, @Argument studentId: UUID, @ContextValue currentUser: LoggedInUser): List<UmlStudentSolution> =
        service.solutionsOf(exercise, studentId, currentUser)

    @SchemaMapping(typeName = "UmlExercise")
    fun latestSolution(exercise: VisibleUmlExercise, @Argument studentId: UUID, @ContextValue currentUser: LoggedInUser): UmlStudentSolution? =
        service.solutionsOf(exercise, studentId, currentUser).lastOrNull()

    @MutationMapping
    fun createUMLAssessment(
        @Argument assessmentInput: CreateAssessmentInput,
        @Argument createUmlExerciseInput: CreateUmlExerciseInput,
        @ContextValue currentUser: LoggedInUser,
    ): Assessment = service.createAssessment(assessmentInput, createUmlExerciseInput, currentUser)

    @MutationMapping
    fun mutateUmlExercise(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): UmlExerciseUnderChange {
        service.requireAccess(assessmentId, currentUser)
        return UmlExerciseUnderChange(assessmentId)
    }

    @SchemaMapping(typeName = "UmlExerciseMutation")
    fun updateTutorSolution(
        exercise: UmlExerciseUnderChange,
        @Argument tutorSolution: UmlDiagramInput,
        @ContextValue currentUser: LoggedInUser,
    ): VisibleUmlExercise = service.updateTutorSolution(exercise.assessmentId, tutorSolution, currentUser)

    @SchemaMapping(typeName = "UmlExerciseMutation")
    fun updateUmlExercise(
        exercise: UmlExerciseUnderChange,
        @Argument input: UpdateUmlExerciseInput,
        @ContextValue currentUser: LoggedInUser,
    ): VisibleUmlExercise = service.update(exercise.assessmentId, input, currentUser)

    @SchemaMapping(typeName = "UmlExerciseMutation")
    fun createUmlSolution(
        exercise: UmlExerciseUnderChange,
        @Argument studentId: UUID,
        @Argument createFromPrevious: Boolean,
        @ContextValue currentUser: LoggedInUser,
    ): UmlStudentSolution = service.createSolution(exercise.assessmentId, studentId, createFromPrevious, currentUser)

    @SchemaMapping(typeName = "UmlExerciseMutation")
    fun saveStudentSolution(
        exercise: UmlExerciseUnderChange,
        @Argument studentId: UUID,
        @Argument diagram: UmlDiagramInput,
        @Argument solutionId: UUID?,
        @Argument submit: Boolean,
        @ContextValue currentUser: LoggedInUser,
    ): UmlStudentSolution = service.saveSolution(exercise.assessmentId, studentId, diagram, solutionId, submit, currentUser)

    @SchemaMapping(typeName = "UmlExerciseMutation")
    fun evaluateLatestSolution(
        exercise: UmlExerciseUnderChange,
        @Argument studentId: UUID,
        @ContextValue currentUser: LoggedInUser,
    ): UmlStudentSolution = service.evaluateLatest(exercise.assessmentId, studentId, currentUser)

    @SchemaMapping(typeName = "UmlExerciseMutation")
    fun gradeSolution(
        exercise: UmlExerciseUnderChange,
        @Argument solutionId: UUID,
        @Argument points: Int,
        @Argument comment: String,
        @ContextValue currentUser: LoggedInUser,
    ): UmlStudentSolution = service.gradeSolution(exercise.assessmentId, solutionId, points, comment, currentUser)

    @SchemaMapping(typeName = "UmlExerciseMutation")
    fun confirmEvaluation(
        exercise: UmlExerciseUnderChange,
        @Argument solutionId: UUID,
        @Argument feedbackId: UUID,
        @ContextValue currentUser: LoggedInUser,
    ): UmlStudentSolution = service.confirmEvaluation(exercise.assessmentId, solutionId, feedbackId, currentUser)
}
