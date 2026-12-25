package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.BuildPhase
import de.unistuttgart.iste.meitrex.generated.dto.BuildStatus
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateProgrammingExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.GitCredential
import de.unistuttgart.iste.meitrex.generated.dto.IdeLaunch
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingLanguageTemplate
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepository
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingTestCase
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingTestCaseInput
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingTestRef
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingTestResult
import de.unistuttgart.iste.meitrex.generated.dto.TestVisibility
import de.unistuttgart.iste.meitrex.generated.dto.UpdateProgrammingExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.exercise.BuildStatusStream
import de.unistuttgart.iste.meitrex.programming.exercise.CloneUrls
import de.unistuttgart.iste.meitrex.programming.exercise.ExerciseService
import de.unistuttgart.iste.meitrex.programming.exercise.ExerciseView
import de.unistuttgart.iste.meitrex.programming.exercise.GIT_USER
import de.unistuttgart.iste.meitrex.programming.exercise.LanguageTemplates
import de.unistuttgart.iste.meitrex.programming.exercise.ParticipationView
import de.unistuttgart.iste.meitrex.programming.exercise.ResultView
import de.unistuttgart.iste.meitrex.programming.exercise.SetupView
import de.unistuttgart.iste.meitrex.programming.exercise.SubmissionView
import de.unistuttgart.iste.meitrex.programming.exercise.Views
import de.unistuttgart.iste.meitrex.programming.exercise.toDto
import de.unistuttgart.iste.meitrex.programming.grading.BuildLogs
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseRepository
import graphql.schema.DataFetchingEnvironment
import org.springframework.data.repository.findByIdOrNull
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.stereotype.Controller
import reactor.core.publisher.Flux
import java.net.URI
import java.time.OffsetDateTime
import java.util.UUID

@Controller
class ProgrammingController(
    private val properties: ProgrammingProperties,
    private val service: ExerciseService,
    private val views: Views,
    private val templates: LanguageTemplates,
    private val exercises: ExerciseRepository,
    private val repositories: RepositoryRepository,
    private val participations: ParticipationRepository,
    private val testCases: TestCaseRepository,
    private val submissions: SubmissionStore,
    private val status: BuildStatusStream,
    private val logs: BuildLogs,
    private val cloneUrls: CloneUrls,
    private val contents: ContentApi,
) {
    // --- queries ---

    @QueryMapping
    fun programmingLanguageTemplates(@ContextValue currentUser: LoggedInUser) = templates.offered().map { template ->
        ProgrammingLanguageTemplate(
            template.id, template.name, template.image, template.phases.map { BuildPhase(it.name, it.script, it.resultPaths, it.studentLog, it.studentMessage) },
        )
    }

    @QueryMapping
    fun programmingSubmission(@Argument id: UUID, @ContextValue currentUser: LoggedInUser): SubmissionView? {
        val row = submissions.byId(id) ?: return null
        val exercise = ExerciseView(exercises.getOrThrow(row.exerciseId), currentUser)
        if (!exercise.isStaff && row.participationId?.let { exercise.isOpenToOwnerOf(participations.getOrThrow(it)) } != true) return null
        return views.submission(exercise, row, testCases.findByExerciseIdOrderByName(exercise.entity.id))
    }

    @QueryMapping
    fun programmingParticipation(@Argument id: UUID, @ContextValue currentUser: LoggedInUser): ParticipationView? {
        val participation = participations.findByIdOrNull(id) ?: return null
        val exercise = ExerciseView(exercises.getOrThrow(participation.exerciseId), currentUser)
        return if (exercise.isStaff || exercise.isOpenToOwnerOf(participation)) views.participation(exercise, participation) else null
    }

    /** Whether the viewer owns [participation] and may use the course at present. */
    private fun ExerciseView.isOpenToOwnerOf(participation: ParticipationEntity) =
        participation.userId == viewer.id && viewer.hasAccessToCourse(entity.courseId)

    @BatchMapping(typeName = "Assignment")
    fun programmingExercise(assignments: List<Assignment>, @ContextValue currentUser: LoggedInUser): Map<Assignment, ExerciseView> {
        if (!properties.enabled) return emptyMap()
        val byId = exercises.findAllById(assignments.map { it.assessmentId }).filter { currentUser.hasAccessToCourse(it.courseId) }.associateBy { it.id }
        return assignments.distinct().mapNotNull { assignment -> byId[assignment.assessmentId]?.let { assignment to ExerciseView(it, currentUser) } }.toMap()
    }

    // --- mutations ---

    @MutationMapping
    fun createProgrammingAssessment(
        @Argument assessmentInput: CreateAssessmentInput,
        @Argument input: CreateProgrammingExerciseInput,
        @ContextValue currentUser: LoggedInUser,
    ): AssignmentAssessment = service.create(assessmentInput, input, currentUser)

    @MutationMapping
    fun updateProgrammingExercise(
        @Argument assessmentId: UUID,
        @Argument input: UpdateProgrammingExerciseInput,
        environment: DataFetchingEnvironment,
        @ContextValue currentUser: LoggedInUser,
    ): ExerciseView {
        val cleared = environment.getArgument<Map<String, Any?>>("input")!!.filterValues { it == null }.keys
        return ExerciseView(service.update(assessmentId, input, cleared, currentUser), currentUser)
    }

    @MutationMapping
    fun updateProgrammingTestCases(
        @Argument assessmentId: UUID,
        @Argument input: List<ProgrammingTestCaseInput>,
        @ContextValue currentUser: LoggedInUser,
    ): List<ProgrammingTestCase> = service.updateTestCases(assessmentId, input, currentUser).map { it.toDto() }

    @MutationMapping
    fun rebuildProgrammingExercise(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser) = service.rebuild(assessmentId, currentUser)

    @MutationMapping
    fun setProgrammingExtension(@Argument participationId: UUID, @Argument dueDate: OffsetDateTime?, @ContextValue currentUser: LoggedInUser): ParticipationView {
        val participation = service.setExtension(participationId, dueDate, currentUser)
        return views.participation(ExerciseView(exercises.getOrThrow(participation.exerciseId), currentUser), participation)
    }

    @MutationMapping
    fun startProgrammingExercise(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): ParticipationView {
        val participation = service.start(assessmentId, currentUser)
        return views.participation(ExerciseView(exercises.getOrThrow(assessmentId), currentUser), participation)
    }

    @MutationMapping
    fun requestProgrammingBuild(@Argument repositoryId: UUID, @ContextValue currentUser: LoggedInUser): SubmissionView =
        programmingSubmission(service.requestBuild(repositoryId, currentUser), currentUser)!!

    @MutationMapping
    fun gitCredential(@Argument repositoryId: UUID, @ContextValue currentUser: LoggedInUser): GitCredential {
        val (token, cloneUrl) = service.credential(repositoryId, currentUser)
        // the command asks for the token instead of containing it, which keeps it out of the shell's history
        return GitCredential(GIT_USER, token.token, URI(cloneUrl).toURL(), "git clone ${cloneUrls.withUser(cloneUrl)}", token.expiresAt)
    }

    @MutationMapping
    fun revokeGitCredentials(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): Boolean {
        service.revokeCredentials(assessmentId, currentUser)
        return true
    }

    @MutationMapping
    fun startIdeSession(@Argument repositoryId: UUID, @ContextValue currentUser: LoggedInUser) =
        IdeLaunch(URI(service.ideLink(repositoryId, currentUser)).toURL())

    // --- subscription ---

    @SubscriptionMapping
    fun programmingBuildStatus(@Argument participationId: UUID, @ContextValue currentUser: LoggedInUser): Flux<BuildStatus> {
        val participation = participations.getOrThrow(participationId)
        val exercise = ExerciseView(exercises.getOrThrow(participation.exerciseId), currentUser)
        if (!exercise.isStaff && !exercise.isOpenToOwnerOf(participation)) throw MeitrexNotFoundException("Participation", participationId)
        return status.ofParticipation(participationId, exercise.isStaff)
    }

    @SubscriptionMapping
    fun programmingExerciseBuildStatus(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): Flux<BuildStatus> {
        currentUser.requireAccessToCourse(exercises.getOrThrow(assessmentId).courseId, UserRoleInCourse.TUTOR)
        return status.ofExercise(assessmentId)
    }

    // --- fields ---

    /** Empty for students until they may work on it; whoever has started can go on reading. */
    @SchemaMapping(typeName = "ProgrammingExercise")
    fun problemStatement(exercise: ExerciseView): String {
        val id = exercise.entity.id
        val userId = exercise.viewer.id
        val isOpen = exercise.isStaff || exercise.entity.isReleased(OffsetDateTime.now()) &&
            (contents.isAvailableToBeWorkedOn(id, userId) || participations.findByExerciseIdAndUserId(id, userId) != null)
        return if (isOpen) exercise.entity.problemStatement else ""
    }

    @SchemaMapping(typeName = "ProgrammingExercise")
    fun ideAvailable(exercise: ExerciseView) = service.ideOpens(exercise.entity)

    @BatchMapping(typeName = "ProgrammingExercise")
    fun hiddenTestCount(views: List<ExerciseView>): Map<ExerciseView, Int> {
        val hidden = testCases.findByExerciseIdIn(views.map { it.entity.id }).filter { it.active && it.visibility == TestVisibility.AFTER_DUE_DATE }.groupBy { it.exerciseId }
        return views.associateWith { if (it.entity.resultsReleasedAt == null) hidden[it.entity.id].orEmpty().size else 0 }
    }

    @BatchMapping(typeName = "ProgrammingExercise")
    fun myParticipation(exerciseViews: List<ExerciseView>, @ContextValue currentUser: LoggedInUser): Map<ExerciseView, ParticipationView> {
        val mine = participations.findByExerciseIdInAndUserId(exerciseViews.map { it.entity.id }, currentUser.id).associateBy { it.exerciseId }
        val pairs = exerciseViews.mapNotNull { exercise -> mine[exercise.entity.id]?.let { exercise to it } }
        return pairs.map { it.first }.zip(views.participations(pairs)).toMap()
    }

    @SchemaMapping(typeName = "ProgrammingExercise")
    fun setup(exercise: ExerciseView): SetupView? = if (exercise.isStaff) SetupView(exercise) else null

    @SchemaMapping(typeName = "ProgrammingExerciseSetup")
    fun repositories(setup: SetupView): List<ProgrammingRepository> =
        repositories.findByExerciseIdAndKindNot(setup.exercise.entity.id, ProgrammingRepositoryKind.STUDENT).sortedBy { it.kind }.map { views.repository(setup.exercise, it) }

    @SchemaMapping(typeName = "ProgrammingExerciseSetup")
    fun testCases(setup: SetupView): List<ProgrammingTestCase> = testCases.findByExerciseIdOrderByName(setup.exercise.entity.id).map { it.toDto() }

    @SchemaMapping(typeName = "ProgrammingExerciseSetup")
    fun templateBuild(setup: SetupView) = views.staffBuild(setup.exercise, ProgrammingRepositoryKind.TEMPLATE)

    @SchemaMapping(typeName = "ProgrammingExerciseSetup")
    fun solutionBuild(setup: SetupView) = views.staffBuild(setup.exercise, ProgrammingRepositoryKind.SOLUTION)

    @SchemaMapping(typeName = "ProgrammingExerciseSetup")
    fun participations(setup: SetupView): List<ParticipationView> =
        views.participations(participations.findByExerciseId(setup.exercise.entity.id).sortedBy { it.startedAt }.map { setup.exercise to it })

    @SchemaMapping(typeName = "ProgrammingParticipation")
    fun submissions(participation: ParticipationView, @Argument first: Int) = participation.all.take(first.coerceAtLeast(0))

    @BatchMapping(typeName = "ProgrammingResult")
    fun tests(results: List<ResultView>): Map<ResultView, List<ProgrammingTestResult>> {
        val rows = views.testResults(results)
        return results.associateWith { result ->
            rows[result.row.id].orEmpty().map { ProgrammingTestResult(ProgrammingTestRef(it.testCaseId, it.name), it.outcome, it.message, it.durationMs) }
        }
    }

    @BatchMapping(typeName = "ProgrammingResult")
    fun log(results: List<ResultView>): Map<ResultView, String> {
        // one request can ask for courses in which the user has different roles
        val content = results.groupBy { it.isStaff }.map { (isStaff, group) -> logs.read(group.map { it.row.jobId }, isStaff) }.reduce { all, part -> all + part }
        return results.filter { it.row.jobId in content }.associateWith { content.getValue(it.row.jobId) }
    }
}
