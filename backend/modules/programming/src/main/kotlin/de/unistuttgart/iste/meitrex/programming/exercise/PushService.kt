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
import de.unistuttgart.iste.meitrex.programming.build.BuildConfig
import de.unistuttgart.iste.meitrex.programming.build.BuildPriority
import de.unistuttgart.iste.meitrex.programming.build.BuildRequest
import de.unistuttgart.iste.meitrex.programming.build.SubmissionRow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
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
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
    private val storage: GitStorage,
    private val status: BuildStatusStream,
    private val events: DomainEvents,
    private val cloneUrls: CloneUrls,
    private val limits: BuildLimits,
    private val transaction: TransactionTemplate,
    private val web: WebProperties,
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
        return access.pushRefusal(exercise, participation, UserRoleInCourse.TUTOR, submissions.countedSubmissions(participation.id))
    }

    /** The push cannot be undone any more, so this never throws. Returns what git shows to the user. */
    fun accepted(push: GitDecision.Allowed, commitSha: String): String = try {
        val submission = record(push.repository.id, commitSha, push.userId)?.let(submissions::byId)
        if (submission?.state == BuildState.ERROR) "Your commit is saved, but the exercise cannot be built at present. Its lecturers can see why.\n"
        else "Your commit is queued for building. Results: ${web.publicUrl}\n"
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

    /** Makes sure that the newest commit has a build, and repeats one that failed through no fault of the code. */
    fun requestBuild(repositoryId: UUID, userId: UUID): UUID {
        val repository = repositories.getOrThrow(repositoryId)
        val head = storage.head(repositoryId)
        val present = submissions.byCommit(repositoryId, head)
            ?: return record(repositoryId, head, userId) ?: throw InvalidInputException("Tests are built together with the solution.")
        if (present.state in SubmissionRow.NOT_COUNTED) {
            val priority = if (repository.kind == ProgrammingRepositoryKind.STUDENT) BuildPriority.STUDENT else BuildPriority.STAFF
            rebuild(exercises.getOrThrow(repository.exerciseId), present.id, priority)
        }
        return present.id
    }

    @Transactional
    fun rebuild(exercise: ExerciseEntity, submissionId: UUID, priority: BuildPriority) {
        submissions.enqueue(submissionId, buildRequest(exercise, priority))
        status.changed(submissionId)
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
            rebuild(exercise, it.id, BuildPriority.STAFF)
            return it.id
        }
        return submissions.add(repository.id, null, repository.headSha, userId, buildRequest(exercise, BuildPriority.STAFF)).also(status::changed)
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
        val submissionId = submissions.add(repository.id, participation.id, commitSha, userId, buildRequest(exercise, BuildPriority.STUDENT))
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

    private fun buildRequest(exercise: ExerciseEntity, priority: BuildPriority) = BuildRequest(
        testsSha = repositories.findByExerciseIdAndKind(exercise.id, ProgrammingRepositoryKind.TESTS).headSha,
        config = limits.apply(exercise.buildConfig()),
        priority = priority,
        problem = limits.problem(exercise),
    )
}

fun ExerciseEntity.buildConfig() = BuildConfig(
    buildImage, buildPhases, assignmentPaths, BuildProtocol.Network.valueOf(network.name), timeoutSeconds, cpuMillis, memoryMb,
)
