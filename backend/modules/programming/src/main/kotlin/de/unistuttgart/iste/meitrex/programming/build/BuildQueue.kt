package de.unistuttgart.iste.meitrex.programming.build

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import de.unistuttgart.iste.meitrex.programming.exercise.BuildStatusStream
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import de.unistuttgart.iste.meitrex.programming.json
import de.unistuttgart.iste.meitrex.programming.now
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.programming.persistence.lockExercise
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.module.kotlin.readValue
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipOutputStream

/** Only for failures of the agent, never of the code: three in a row do not go away by themselves, and staff can start the build again. */
private const val MAX_ATTEMPTS = 3

/** Every so many claims a bulk rebuild goes first, so that a long queue of pushes slows it down but does not stop it. */
private const val REBUILD_SHARE = 5

/** The agent no longer holds the job: the lease ran out, or a newer build replaced it. */
class LeaseLostException : RuntimeException("The lease is lost.")

/** Jobs for build agents, kept in the database. An agent leases a job; if it falls silent, the job is given to another. */
@Service
class BuildQueue(
    private val jdbc: JdbcClient,
    private val properties: ProgrammingProperties,
    private val transaction: TransactionTemplate,
    private val submissions: SubmissionStore,
    private val repositories: RepositoryRepository,
    private val storage: GitStorage,
    private val grading: GradingService,
    private val status: BuildStatusStream,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val random = SecureRandom()
    private val claims = AtomicInteger()

    /** Waits a while for a job, so that agents learn of new ones quickly without asking all the time. */
    fun claim(agent: String): BuildProtocol.Job? {
        val end = System.nanoTime() + Duration.ofSeconds(properties.builds.claimWaitSeconds).toNanos()
        while (true) {
            transaction.execute { tryClaim(agent) }?.let { return it }
            if (System.nanoTime() >= end) return null
            Thread.sleep(500)
        }
    }

    private fun tryClaim(agent: String): BuildProtocol.Job? {
        val lease = HexFormat.of().formatHex(ByteArray(32).also(random::nextBytes))
        val (job, config) = jdbc.sql(
            """update programming.build_job set state = 'RUNNING', phase = null, agent = :agent, attempt = attempt + 1, lease_hash = :lease,
                   lease_until = :until, started_at = :now
               where id = (select id from programming.build_job where state = 'QUEUED'
                           order by (:rebuildFirst and priority = :rebuild) desc, priority, queued_at, id
                           for update skip locked limit 1)
               returning id, submission_id, config""",
        ).param("agent", agent.take(100)).param("lease", hash(lease)).param("until", leaseEnd()).param("now", now())
            .param("rebuildFirst", claims.incrementAndGet() % REBUILD_SHARE == 0).param("rebuild", BuildPriority.REBUILD.value)
            .query { row, _ ->
                status.changed(row.uuid("submission_id")!!)
                row.uuid("id")!! to json.readValue<BuildConfig>(row.getString("config"))
            }.optional().orElse(null) ?: return null
        return BuildProtocol.Job(
            job, lease, config.image, config.phases, config.network, config.timeoutSeconds, config.cpuMillis, config.memoryMb,
            hiddenTests = config.hiddenTests.takeIf { config.scope == TestScope.COMPARE },
        )
    }

    /** Writes the files of a build as a zip: the tests at the top, the submission's allowed paths below `assignment/`. */
    fun writeInput(jobId: UUID, lease: String, target: OutputStream) {
        val (submissionId, testsSha, config) = jdbc.sql("select submission_id, tests_sha, config from programming.build_job where $HELD")
            .held(jobId, lease).query { row, _ ->
                Triple(row.uuid("submission_id")!!, row.getString("tests_sha"), json.readValue<BuildConfig>(row.getString("config")))
            }.optional().orElseThrow { LeaseLostException() }
        val submission = submissions.byId(submissionId) ?: throw LeaseLostException()
        val tests = repositories.findByExerciseIdAndKind(repositories.getOrThrow(submission.repositoryId).exerciseId, ProgrammingRepositoryKind.TESTS)
        // Not closed after an error: that would make a complete archive of the first files.
        val zip = ZipOutputStream(target)
        // whatever is in the container, the code of the student can read
        val heldBack = config.hiddenTests.takeIf { config.scope == TestScope.VISIBLE }
        storage.export(tests.id, testsSha, listOf("."), without = listOfNotNull("assignment", heldBack), prefix = "", zip)
        storage.export(submission.repositoryId, submission.commitSha, config.assignmentPaths, without = emptyList(), prefix = "assignment/", zip)
        zip.finish()
    }

    @Transactional
    fun heartbeat(jobId: UUID, lease: String, phase: String?): BuildProtocol.HeartbeatResponse {
        val submission = jdbc.sql(
            """update programming.build_job set lease_until = :until, phase = :phase where $HELD
               returning submission_id, old.phase as old_phase""",
        ).param("until", leaseEnd()).param("phase", phase?.take(50)).held(jobId, lease)
            .query { row, _ -> row.uuid("submission_id")!! to row.getString("old_phase") }.optional().orElse(null)
            ?: return BuildProtocol.HeartbeatResponse(cancel = true)
        if (submission.second != phase) status.changed(submission.first)
        return BuildProtocol.HeartbeatResponse(cancel = false)
    }

    @Transactional
    fun finish(jobId: UUID, lease: String, result: BuildProtocol.Result) {
        lockExerciseOf(jobId)
        val submissionId = close(jobId, lease, result.outcome.name, error = null)
        grading.grade(submissionId, jobId, result)
        status.changed(submissionId)
    }

    /** A build of the solution can change what counts for everybody. */
    private fun lockExerciseOf(jobId: UUID) {
        val (exerciseId, kind) = jdbc.sql(
            """select rp.exercise_id, rp.kind from programming.build_job j join programming.submission s on s.id = j.submission_id
               join programming.repository rp on rp.id = s.repository_id where j.id = :id""",
        ).param("id", jobId).query { row, _ -> row.uuid("exercise_id")!! to row.getString("kind") }.optional().orElseThrow { LeaseLostException() }
        jdbc.lockExercise(exerciseId, shared = kind != ProgrammingRepositoryKind.SOLUTION.name)
    }

    @Transactional
    fun fail(jobId: UUID, lease: String, failure: BuildProtocol.Failure) {
        log.warn("Build {} failed on the agent: {}", jobId, failure.reason)
        val attempt = jdbc.sql("select attempt from programming.build_job where $HELD for update").held(jobId, lease)
            .query(Int::class.java).optional().orElseThrow { LeaseLostException() }
        if (failure.retryable && attempt < MAX_ATTEMPTS) {
            requeue("id = :id", jobId)
        } else {
            status.changed(close(jobId, lease, "ERROR", failure.reason.take(2000)))
        }
    }

    /** Gives jobs of silent agents to others. */
    @Transactional
    fun recoverExpired() {
        requeue("state = 'RUNNING' and lease_until < now() and attempt < $MAX_ATTEMPTS")
        jdbc.sql(
            """update programming.build_job set state = 'ERROR', lease_hash = null, lease_until = null, finished_at = now(),
                   error = 'The build agent stopped answering.'
               where state = 'RUNNING' and lease_until < now() returning submission_id""",
        ).query { row, _ -> row.uuid("submission_id")!! }.list().forEach(status::changed)
    }

    private fun requeue(condition: String, id: UUID? = null) {
        jdbc.sql(
            """update programming.build_job set state = 'QUEUED', phase = null, agent = null, lease_hash = null, lease_until = null, started_at = null
               where $condition returning submission_id""",
        ).let { if (id == null) it else it.param("id", id) }.query { row, _ -> row.uuid("submission_id")!! }.list().forEach(status::changed)
    }

    private fun close(jobId: UUID, lease: String, state: String, error: String?): UUID = jdbc.sql(
        """update programming.build_job set state = :state, error = :error, phase = null, lease_hash = null, lease_until = null, finished_at = :now
           where $HELD returning submission_id""",
    ).param("state", state).param("error", error).param("now", now()).held(jobId, lease)
        .query { row, _ -> row.uuid("submission_id")!! }.optional().orElseThrow { LeaseLostException() }

    private fun JdbcClient.StatementSpec.held(jobId: UUID, lease: String) = param("id", jobId).param("lease", hash(lease))

    private fun leaseEnd() = now().plusSeconds(properties.builds.leaseSeconds)

    private fun hash(lease: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(lease.toByteArray()))

    private companion object {
        const val HELD = "id = :id and state = 'RUNNING' and lease_hash = :lease"
    }
}
