package de.unistuttgart.iste.meitrex.programming.exercise

import de.unistuttgart.iste.meitrex.contracts.event.StudentCodeSubmittedEvent
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.BuildState
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.WebProperties
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import de.unistuttgart.iste.meitrex.programming.ProgrammingSettings
import de.unistuttgart.iste.meitrex.programming.build.BuildConfig
import de.unistuttgart.iste.meitrex.programming.build.BuildPriority
import de.unistuttgart.iste.meitrex.programming.build.BuildRequest
import de.unistuttgart.iste.meitrex.programming.build.SubmissionRow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.build.TestScope
import de.unistuttgart.iste.meitrex.programming.git.DEFAULT_BRANCH
import de.unistuttgart.iste.meitrex.programming.git.GitAccess
import de.unistuttgart.iste.meitrex.programming.git.GitDecision
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import de.unistuttgart.iste.meitrex.programming.now
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryEntity
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Of the code for the tutor. It reads far less at once; the rest is generated or data. */
private const val MAX_SHARED_FILE = 100 * 1024
private const val MAX_SHARED_FILES = 1024 * 1024

/** What follows from a push: a submission, a build, and the student's code for the other modules. */
@Service
class PushService(
    private val access: GitAccess,
    private val exercises: ExerciseRepository,
    private val repositories: RepositoryRepository,
    private val participations: ParticipationRepository,
    private val submissions: SubmissionStore,
    private val testCases: TestCaseRepository,
    private val storage: GitStorage,
    private val status: BuildStatusStream,
    private val events: DomainEvents,
    private val cloneUrls: CloneUrls,
    private val limits: BuildLimits,
    private val transaction: TransactionTemplate,
    private val web: WebProperties,
    private val settings: SettingsService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Pushes that are in the repository but that the database does not know because it failed. */
    private val unrecorded: MutableMap<UUID, UUID> = ConcurrentHashMap()

    /** Checks once more what [GitAccess] checked when the push began. */
    fun refusal(push: GitDecision.Allowed): String? {
        if (push.repository.kind != ProgrammingRepositoryKind.STUDENT) return null
        val exercise = exercises.getOrThrow(push.exercise.id)
        val participation = participations.findByRepositoryId(push.repository.id) ?: return "The repository was deleted."
        // the course role was checked a moment ago; what can change during a push are due date and number of submissions
        access.pushRefusal(exercise, participation, UserRoleInCourse.TUTOR, submissions.countedSubmissions(participation.id))?.let { return it }
        return rateRefusal(participation.id)
    }

    /** Keeps one participation from filling the database with hand-ins faster than anyone works, e.g. from a script in a loop. */
    private fun rateRefusal(participationId: UUID): String? {
        val (today, lastMinute) = submissions.pushCounts(participationId)
        if (settings.isReached(ProgrammingSettings.PUSHES_PER_MINUTE, lastMinute.toLong())) return "You are pushing too fast. Wait a minute, then push again."
        if (settings.isReached(ProgrammingSettings.PUSHES_PER_DAY, today.toLong())) {
            return "You have reached the limit of ${settings.get(ProgrammingSettings.PUSHES_PER_DAY)} hand-ins for this exercise today. Try again tomorrow."
        }
        return null
    }

    /** The push cannot be undone any more, so this never throws. Returns what git shows to the user. */
    fun accepted(push: GitDecision.Allowed, commitSha: String): String = try {
        val submission = record(push.repository.id, commitSha, push.userId)?.let(submissions::byId)
        if (submission?.state == BuildState.ERROR) "Your commit is saved, but the exercise cannot be built at present. Its lecturers can see why.\n"
        else "Your commit is queued for building. Results: ${web.publicUrl}/courses/${push.exercise.courseId}/assignment/${push.exercise.id}\n"
    } catch (e: Exception) {
        if (!repositories.existsById(push.repository.id)) return "The repository was deleted.\n"
        log.error("Could not record a push to repository {}", push.repository.id, e)
        unrecorded[push.repository.id] = push.userId
        "Your commit is saved, but the build could not be queued yet. It will be tried again.\n"
    }

    fun recordMissed() = unrecorded.forEach { (repositoryId, userId) ->
        try {
            if (repositories.existsById(repositoryId)) record(repositoryId, storage.head(repositoryId), userId)
            unrecorded.remove(repositoryId)
        } catch (e: Exception) {
            log.error("Still could not record a push to repository {}", repositoryId, e)
        }
    }

    /**
     * Makes sure that the newest push has a build, and repeats one that failed through no fault of the code. The copy of the
     * template that a student starts with is not built: it would count as a hand-in, and could be the only one allowed.
     */
    fun requestBuild(repositoryId: UUID, userId: UUID, asStaff: Boolean): UUID {
        val repository = repositories.getOrThrow(repositoryId)
        val head = storage.head(repositoryId)
        val present = submissions.byCommit(repositoryId, head)
        if (present == null) {
            // a push whose build was not recorded has moved the branch, but not headSha
            if (head == repository.headSha) throw InvalidInputException(
                when {
                    repository.kind == ProgrammingRepositoryKind.TESTS -> "Tests are built together with the solution."
                    asStaff && participations.findByRepositoryId(repositoryId)?.userId != userId -> "This student has not handed in anything yet."
                    else -> "Nothing has been pushed to your repository yet."
                },
            )
            // a new counted submission must keep the push window: a student must not get one after the due date or past the limit
            if (!asStaff && repository.kind == ProgrammingRepositoryKind.STUDENT) {
                val exercise = exercises.getOrThrow(repository.exerciseId)
                val participation = participations.findByRepositoryId(repositoryId) ?: throw InvalidInputException("The repository was deleted.")
                access.pushRefusal(exercise, participation, UserRoleInCourse.STUDENT, submissions.countedSubmissions(participation.id))
                    ?.let { throw InvalidInputException(it) }
            }
            return record(repositoryId, head, userId) ?: throw InvalidInputException("Tests are built together with the solution.")
        }
        val exercise = exercises.getOrThrow(repository.exerciseId)
        val priority = if (repository.kind == ProgrammingRepositoryKind.STUDENT) BuildPriority.STUDENT else BuildPriority.STAFF
        val failed = submissions.ofRepositories(listOf(repositoryId)).getValue(repositoryId).filter {
            // an older one with a result was built again because it counts, for example at the release
            if (it.id == present.id) it.state in SubmissionRow.NOT_COUNTED else it.state == BuildState.ERROR && it.result != null
        }
        failed.forEach { repeat(exercise, it, priority) }
        return failed.firstOrNull()?.id ?: present.id
    }

    /** Builds with the present tests what was built before, also at the release: then what students have seen stays. */
    @Transactional
    fun repeat(exercise: ExerciseEntity, submission: SubmissionRow, priority: BuildPriority) {
        val isForRelease = exercise.resultsReleasedAt == null && submissions.scope(submission.jobId) == TestScope.RELEASE
        rebuild(exercise, submission, priority, TestScope.RELEASE.takeIf { isForRelease })
    }

    @Transactional
    fun rebuild(exercise: ExerciseEntity, submission: SubmissionRow, priority: BuildPriority, scope: TestScope? = null) {
        submissions.enqueue(submission.id, buildRequest(exercise, priority, scope ?: exercise.scopeFor(repositories.getOrThrow(submission.repositoryId).kind)))
        status.changed(submission.id)
    }

    /** Builds template and solution with the present tests and settings. */
    @Transactional
    fun buildStaffRepositories(exercise: ExerciseEntity, userId: UUID) {
        exercises.flush()
        listOf(ProgrammingRepositoryKind.SOLUTION, ProgrammingRepositoryKind.TEMPLATE)
            .forEach { build(exercise, repositories.findByExerciseIdAndKind(exercise.id, it), userId) }
    }

    private fun build(exercise: ExerciseEntity, repository: RepositoryEntity, userId: UUID): UUID {
        submissions.byCommit(repository.id, repository.headSha)?.let {
            rebuild(exercise, it, BuildPriority.STAFF)
            return it.id
        }
        return submissions.add(repository.id, null, repository.headSha, userId, buildRequest(exercise, BuildPriority.STAFF, exercise.scopeFor(repository.kind))).also(status::changed)
    }

    /** Returns the submission, or null for the tests, which are not built by themselves. */
    private fun record(repositoryId: UUID, commitSha: String, userId: UUID): UUID? {
        val isStudent = repositories.getOrThrow(repositoryId).kind == ProgrammingRepositoryKind.STUDENT
        val paths = exercises.getOrThrow(repositories.getOrThrow(repositoryId).exerciseId).assignmentPaths
        // read before the transaction, which would hold a database connection meanwhile
        val files = if (isStudent) storage.textFiles(repositoryId, commitSha, paths, MAX_SHARED_FILE, MAX_SHARED_FILES) else emptyMap()
        return transaction.execute { record(repositoryId, commitSha, userId, files) }
    }

    private fun record(repositoryId: UUID, commitSha: String, userId: UUID, files: Map<String, String>): UUID? {
        val repository = repositories.getOrThrow(repositoryId)
        val exercise = exercises.getOrThrow(repository.exerciseId)
        repository.headSha = commitSha
        repositories.flush()
        return when (repository.kind) {
            ProgrammingRepositoryKind.STUDENT -> recordStudent(exercise, repository, commitSha, userId, files)
            ProgrammingRepositoryKind.TESTS -> null.also { buildStaffRepositories(exercise, userId) }
            else -> build(exercise, repository, userId)
        }
    }

    private fun recordStudent(exercise: ExerciseEntity, repository: RepositoryEntity, commitSha: String, userId: UUID, files: Map<String, String>): UUID {
        submissions.byCommit(repository.id, commitSha)?.let { return it.id }
        val participation = participations.findByRepositoryId(repository.id)!!
        val submissionId = submissions.add(repository.id, participation.id, commitSha, userId, buildRequest(exercise, BuildPriority.STUDENT, exercise.scopeFor(repository.kind)))
        submissions.ofParticipations(listOf(participation.id)).values.flatten().take(2).forEach { status.changed(it.id) }
        events.publish(
            StudentCodeSubmittedEvent(
                studentId = participation.userId,
                assignmentId = exercise.id,
                courseId = exercise.courseId,
                repositoryUrl = cloneUrls.of(exercise.exerciseKey, repository.slug),
                commitSha = commitSha,
                commitTimestamp = now(), // the commit says what its author wants
                files = files,
                branch = DEFAULT_BRANCH,
            ),
        )
        return submissionId
    }

    private fun ExerciseEntity.scopeFor(kind: ProgrammingRepositoryKind) = when {
        kind == ProgrammingRepositoryKind.SOLUTION -> TestScope.COMPARE
        kind == ProgrammingRepositoryKind.STUDENT && holdsBackTests -> TestScope.VISIBLE
        else -> TestScope.ALL
    }

    private fun buildRequest(exercise: ExerciseEntity, priority: BuildPriority, scope: TestScope) = BuildRequest(
        testsSha = repositories.findByExerciseIdAndKind(exercise.id, ProgrammingRepositoryKind.TESTS).headSha,
        config = limits.apply(exercise.buildConfig()).copy(
            scope = scope,
            heldBack = if (scope != TestScope.VISIBLE) emptySet() else testCases.findByExerciseIdOrderByName(exercise.id).filter { it.heldBack }.map { it.name }.toSet(),
        ),
        priority = priority,
        problem = limits.problem(exercise),
    )
}

fun ExerciseEntity.buildConfig() = BuildConfig(
    buildImage, buildPhases, assignmentPaths, BuildProtocol.Network.valueOf(network.name), timeoutSeconds, cpuMillis, memoryMb, hiddenTests,
)
