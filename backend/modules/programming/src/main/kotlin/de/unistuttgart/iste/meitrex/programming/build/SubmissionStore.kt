package de.unistuttgart.iste.meitrex.programming.build

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.BuildState
import de.unistuttgart.iste.meitrex.programming.grading.Suspicion
import de.unistuttgart.iste.meitrex.programming.grading.readSuspicions
import de.unistuttgart.iste.meitrex.programming.json
import de.unistuttgart.iste.meitrex.programming.now
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.module.kotlin.readValue
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

/** What a build uses, fixed when it is queued, so a later change of the exercise does not affect it. */
data class BuildConfig(
    val image: String,
    val phases: List<BuildProtocol.Phase>,
    val assignmentPaths: List<String>,
    val network: BuildProtocol.Network,
    val timeoutSeconds: Int,
    val cpuMillis: Int,
    val memoryMb: Int,
    val hiddenTests: String? = null,
    val scope: TestScope = TestScope.ALL,
    /** Names of the tests that a [TestScope.VISIBLE] build lacks, as far as known when it is queued. */
    val heldBack: Set<String> = emptySet(),
)

enum class TestScope {
    ALL,

    /** For the solution: all, and which of them are in the directory for hidden tests. */
    COMPARE,

    /** Without the directory for hidden tests. */
    VISIBLE,

    /** All are run, but only what was held back before is taken from the result. */
    RELEASE,
}

/** What is needed to queue a build. With a [problem] it is not run but recorded as an ERROR, which staff can read. */
class BuildRequest(val testsSha: String, val config: BuildConfig, val priority: BuildPriority, val problem: String?)

/** A pushed commit with its latest build and the latest result, if there is one. */
data class SubmissionRow(
    val id: UUID,
    val repositoryId: UUID,
    val exerciseId: UUID,
    val participationId: UUID?,
    val commitSha: String,
    val pushedAt: OffsetDateTime,
    val jobId: UUID,
    val state: BuildState,
    val phase: String?,
    val queuedAt: OffsetDateTime,
    val startedAt: OffsetDateTime?,
    val finishedAt: OffsetDateTime?,
    val error: String?,
    val result: ResultRow?,
) {
    val isOpen get() = state == BuildState.QUEUED || state == BuildState.RUNNING

    /** Counts for the submission policy: not if it was overtaken in the queue or if our infrastructure failed. */
    val counts get() = result != null || state !in NOT_COUNTED

    companion object {
        val NOT_COUNTED = setOf(BuildState.SUPERSEDED, BuildState.CANCELLED, BuildState.ERROR)
    }
}

data class ResultRow(
    val id: UUID,
    val jobId: UUID,
    val buildFailed: Boolean,
    /** Without the penalty. Tests that students can see at any time. */
    val creditsVisible: Double,
    /** Without the penalty. All tests that count. */
    val creditsFull: Double,
    val penalty: Double,
    val gradedAt: OffsetDateTime,
    /** Hidden tests were left out of the build. */
    val heldBack: Boolean,
    /** Which: active tests without an outcome, by what this build did and not by where they are now. */
    val missingTests: Set<UUID>,
    val suspicions: List<Suspicion>,
) {
    fun credits(full: Boolean) = ((if (full) creditsFull else creditsVisible) - penalty).coerceAtLeast(0.0)
}

/**
 * Lower runs first. Staff builds (which make an exercise ready) come before student pushes; bulk rebuilds come last, but
 * [BuildQueue] keeps a share for them, so a flood of student pushes cannot starve them for ever.
 */
enum class BuildPriority(val value: Int) { STAFF(5), STUDENT(10), REBUILD(50) }

@Repository
class SubmissionStore(private val jdbc: JdbcClient) {
    fun byId(id: UUID): SubmissionRow? = rows("s.id = :value", id).singleOrNull()

    fun byCommit(repositoryId: UUID, commitSha: String): SubmissionRow? =
        jdbc.sql("$SELECT where s.repository_id = :repository and s.commit_sha = :sha")
            .param("repository", repositoryId).param("sha", commitSha).query(::toRow).optional().orElse(null)

    /** Newest first. */
    fun ofParticipations(ids: Collection<UUID>): Map<UUID, List<SubmissionRow>> = rows("s.participation_id in (:value)", ids).groupBy { it.participationId!! }

    /** Newest first. */
    fun ofRepositories(ids: Collection<UUID>): Map<UUID, List<SubmissionRow>> = rows("s.repository_id in (:value)", ids).groupBy { it.repositoryId }

    private fun rows(condition: String, value: Any): List<SubmissionRow> =
        if (value is Collection<*> && value.isEmpty()) emptyList()
        else jdbc.sql("$SELECT where $condition order by s.pushed_at desc, s.id desc").param("value", value).query(::toRow).list()

    fun countedSubmissions(participationId: UUID): Int = ofParticipations(listOf(participationId))[participationId].orEmpty().count { it.counts }

    /** How many hand-ins the participation made in the last 24 hours, and in the last minute. */
    fun pushCounts(participationId: UUID): Pair<Int, Int> = jdbc.sql(
        """select count(*) as day, count(*) filter (where pushed_at > :minute) as minute
           from programming.submission where participation_id = :id and pushed_at > :day""",
    ).param("id", participationId).param("day", now().minusHours(24)).param("minute", now().minusMinutes(1))
        .query { row, _ -> row.getInt("day") to row.getInt("minute") }.single()

    fun scope(jobId: UUID): TestScope = json.readValue<BuildConfig>(
        jdbc.sql("select config from programming.build_job where id = :id").param("id", jobId).query(String::class.java).single(),
    ).scope

    /** Place in the queue, starting with 1, of those of [submissionIds] that wait. */
    fun queuePositions(submissionIds: Collection<UUID>): Map<UUID, Int> {
        if (submissionIds.isEmpty()) return emptyMap()
        val positions = mutableMapOf<UUID, Int>()
        jdbc.sql(
            """select submission_id, position from
               (select submission_id, row_number() over (order by priority, queued_at, id) as position from programming.build_job where state = 'QUEUED') q
               where submission_id in (:ids)""",
        ).param("ids", submissionIds).query { row -> positions[row.uuid("submission_id")!!] = row.getInt("position") }
        return positions
    }

    @Transactional
    fun add(repositoryId: UUID, participationId: UUID?, commitSha: String, pushedBy: UUID, build: BuildRequest): UUID {
        val id = UUID.randomUUID()
        jdbc.sql(
            """insert into programming.submission (id, repository_id, participation_id, commit_sha, pushed_by, pushed_at, job_id)
               values (:id, :repository, :participation, :sha, :user, :now, :id)""",
        ).param("id", id).param("repository", repositoryId).param("participation", participationId).param("sha", commitSha)
            .param("user", pushedBy).param("now", now()).update()
        // not the rebuilds of older submissions: those may count
        if (participationId != null) supersede("j.state = 'QUEUED' and s.result_id is null and s.participation_id = :value", participationId)
        enqueue(id, build)
        return id
    }

    /** Replaces an unfinished build of the submission: its result would be outdated. */
    @Transactional
    fun enqueue(submissionId: UUID, build: BuildRequest) {
        supersede("j.state in ('QUEUED', 'RUNNING') and s.id = :value", submissionId)
        val id = UUID.randomUUID()
        jdbc.sql(
            """insert into programming.build_job (id, submission_id, tests_sha, state, priority, config, queued_at, finished_at, error)
               values (:id, :submission, :tests, :state, :priority, :config, :now, :finished, :error)""",
        ).param("id", id).param("submission", submissionId).param("tests", build.testsSha).param("priority", build.priority.value)
            .param("config", json.writeValueAsString(build.config)).param("now", now())
            .param("state", (if (build.problem == null) BuildState.QUEUED else BuildState.ERROR).name)
            .param("finished", if (build.problem == null) null else now()).param("error", build.problem).update()
        jdbc.sql("update programming.submission set job_id = :job where id = :id").param("job", id).param("id", submissionId).update()
    }

    private fun supersede(condition: String, value: UUID) {
        jdbc.sql(
            """update programming.build_job j set state = 'SUPERSEDED', lease_hash = null, lease_until = null, finished_at = :now
               from programming.submission s where s.id = j.submission_id and $condition""",
        ).param("now", now()).param("value", value).update()
    }

    private fun toRow(row: ResultSet, @Suppress("UNUSED_PARAMETER") index: Int) = SubmissionRow(
        id = row.uuid("id")!!,
        repositoryId = row.uuid("repository_id")!!,
        exerciseId = row.uuid("exercise_id")!!,
        participationId = row.uuid("participation_id"),
        commitSha = row.getString("commit_sha"),
        pushedAt = row.time("pushed_at")!!,
        jobId = row.uuid("job_id")!!,
        state = BuildState.valueOf(row.getString("state")),
        phase = row.getString("phase"),
        queuedAt = row.time("queued_at")!!,
        startedAt = row.time("started_at"),
        finishedAt = row.time("finished_at"),
        error = row.getString("error"),
        result = row.uuid("result_id")?.let {
            ResultRow(
                it, row.uuid("result_job")!!, row.getBoolean("build_failed"), row.getDouble("credits_visible"), row.getDouble("credits_full"),
                row.getDouble("penalty"), row.time("graded_at")!!, row.getBoolean("held_back"),
                row.getArray("missing_tests")?.let { ids -> (ids.array as Array<*>).map { id -> id as UUID }.toSet() }.orEmpty(), readSuspicions(row.getString("suspicions")),
            )
        },
    )

    private companion object {
        const val SELECT = """
            select s.id, s.repository_id, rp.exercise_id, s.participation_id, s.commit_sha, s.pushed_at, s.job_id,
                   j.state, j.phase, j.queued_at, j.started_at, j.finished_at, j.error,
                   r.id as result_id, r.job_id as result_job, r.build_failed, r.credits_visible, r.credits_full, r.penalty, r.graded_at,
                   r.held_back, r.suspicions,
                   case when r.held_back then array(
                       select t.id from programming.test_case t left join programming.test_result tr on tr.test_case_id = t.id and tr.result_id = r.id
                       where t.exercise_id = rp.exercise_id and t.active and (tr.outcome = 'HELD_BACK' or t.held_back and tr.outcome is null)) end as missing_tests
            from programming.submission s
            join programming.repository rp on rp.id = s.repository_id
            join programming.build_job j on j.id = s.job_id
            left join programming.result r on r.id = s.result_id"""
    }
}

internal fun ResultSet.uuid(column: String): UUID? = getObject(column, UUID::class.java)
internal fun ResultSet.time(column: String): OffsetDateTime? = getObject(column, OffsetDateTime::class.java)
