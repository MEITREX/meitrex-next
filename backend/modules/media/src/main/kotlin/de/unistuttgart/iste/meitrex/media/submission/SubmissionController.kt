package de.unistuttgart.iste.meitrex.media.submission

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.File
import de.unistuttgart.iste.meitrex.generated.dto.InputResult
import de.unistuttgart.iste.meitrex.generated.dto.InputSubmissionExercise
import de.unistuttgart.iste.meitrex.generated.dto.InputSubmissionSolution
import de.unistuttgart.iste.meitrex.generated.dto.InputTask
import de.unistuttgart.iste.meitrex.generated.dto.InputTaskWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionAssessment
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionExercise
import de.unistuttgart.iste.meitrex.generated.dto.TaskOutput
import de.unistuttgart.iste.meitrex.media.upload.UploadKind
import de.unistuttgart.iste.meitrex.media.upload.Uploads
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.time.OffsetDateTime
import java.util.UUID

/** Parent of the nested task mutations; the generated class would need their results already. */
class SubmissionMutationTarget(val assessmentId: UUID)

/** [SubmissionService] checks what the user may do. */
@Controller
class SubmissionController(private val service: SubmissionService, private val uploads: Uploads) {
    @QueryMapping
    fun submissionExerciseByUser(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser) = service.forStudent(assessmentId, currentUser)

    @QueryMapping
    fun submissionExerciseForLecturer(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser) =
        service.forGraders(assessmentId, currentUser)

    @BatchMapping(typeName = "SubmissionAssessment")
    fun dueDate(assessments: List<SubmissionAssessment>): Map<SubmissionAssessment, OffsetDateTime?> {
        val dates = service.dueDates(assessments.map { it.id })
        return assessments.associateWith { dates[it.id] }
    }

    @MutationMapping
    fun createSubmissionAssessment(
        @Argument assessmentInput: CreateAssessmentInput,
        @Argument submissionExerciseInput: InputSubmissionExercise,
        @ContextValue currentUser: LoggedInUser,
    ) = service.create(assessmentInput, submissionExerciseInput, currentUser)

    @MutationMapping
    fun uploadSolution(@Argument solution: InputSubmissionSolution, @ContextValue currentUser: LoggedInUser) =
        service.addSolution(solution.submissionExerciseId, currentUser)

    @MutationMapping
    fun updateResult(@Argument result: InputResult, @ContextValue currentUser: LoggedInUser) = service.grade(result, currentUser)

    @MutationMapping
    fun createExerciseFile(
        @Argument name: String,
        @Argument assessmentId: UUID,
        @Argument fileSize: Double,
        @ContextValue currentUser: LoggedInUser,
    ) = service.addExerciseFile(assessmentId, name, fileSize.toLong(), currentUser)

    @MutationMapping
    fun deleteExerciseFile(@Argument fileId: UUID, @Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser) =
        service.deleteExerciseFile(assessmentId, fileId, currentUser)

    @MutationMapping
    fun createSolutionFile(
        @Argument name: String,
        @Argument solutionId: UUID,
        @Argument assessmentId: UUID,
        @Argument fileSize: Double,
        @ContextValue currentUser: LoggedInUser,
    ) = service.addSolutionFile(assessmentId, solutionId, name, fileSize.toLong(), currentUser)

    @MutationMapping
    fun deleteSolutionFile(@Argument fileId: UUID, @Argument solutionId: UUID, @ContextValue currentUser: LoggedInUser) =
        service.deleteSolutionFile(solutionId, fileId, currentUser)

    @MutationMapping
    fun confirmSubmissionFileUpload(@Argument fileId: UUID, @ContextValue currentUser: LoggedInUser): File {
        service.requireUploader(fileId, currentUser)
        uploads.confirm(UploadKind.SUBMISSION_FILE, fileId)
        return service.file(fileId)
    }

    @MutationMapping
    fun mutateSubmission(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): SubmissionMutationTarget {
        service.requireManage(assessmentId, currentUser)
        return SubmissionMutationTarget(assessmentId)
    }

    @SchemaMapping(typeName = "SubmissionMutation", field = "addTask")
    fun addTask(
        target: SubmissionMutationTarget,
        @Argument submissionInput: InputTaskWithoutItem,
        @Argument assessmentId: UUID,
        @Argument item: CreateItemInput,
        @ContextValue currentUser: LoggedInUser,
    ): TaskOutput = service.addTask(target.same(assessmentId), submissionInput, item, currentUser)

    @SchemaMapping(typeName = "SubmissionMutation", field = "updateTask")
    fun updateTask(
        target: SubmissionMutationTarget,
        @Argument submissionInput: InputTask,
        @Argument assessmentId: UUID,
        @Argument item: ItemInput,
        @ContextValue currentUser: LoggedInUser,
    ): TaskOutput = service.updateTask(target.same(assessmentId), submissionInput, item, currentUser)

    @SchemaMapping(typeName = "SubmissionMutation", field = "removeTask")
    fun removeTask(target: SubmissionMutationTarget, @Argument itemId: UUID, @ContextValue currentUser: LoggedInUser): SubmissionExercise =
        service.removeTask(target.assessmentId, itemId, currentUser)

    /** Tasks in [input] are ignored, as its description says. */
    @SchemaMapping(typeName = "SubmissionMutation", field = "mutateSubmission")
    fun changeSubmission(
        target: SubmissionMutationTarget,
        @Argument assessmentId: UUID,
        @Argument input: InputSubmissionExercise,
        @ContextValue currentUser: LoggedInUser,
    ): SubmissionExercise = service.setEndDate(target.same(assessmentId), input.endDate, currentUser)

    private fun SubmissionMutationTarget.same(id: UUID): UUID =
        if (id == assessmentId) id else throw InvalidInputException("The nested mutation names another assessment.")
}
