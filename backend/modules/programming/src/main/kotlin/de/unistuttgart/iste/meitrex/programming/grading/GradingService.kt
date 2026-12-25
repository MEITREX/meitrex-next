package de.unistuttgart.iste.meitrex.programming.grading

import de.unistuttgart.iste.meitrex.contracts.assignment.AssignmentApi
import de.unistuttgart.iste.meitrex.contracts.assignment.CodeGrading
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingScoring
import de.unistuttgart.iste.meitrex.generated.dto.TestOutcome
import de.unistuttgart.iste.meitrex.generated.dto.TestVisibility
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionRow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.build.uuid
import de.unistuttgart.iste.meitrex.programming.now
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.lockExercise
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import kotlin.math.abs

private const val MAX_NAME = 255
private const val DEFAULT_REQUIRED_PERCENTAGE = 0.5
private const val ROUNDING = 1e-9

/** Turns build results into credits, gradings and progress. */
@Service
class GradingService(
    private val jdbc: JdbcClient,
    private val batch: NamedParameterJdbcTemplate,
    private val submissions: SubmissionStore,
    private val exercises: ExerciseRepository,
    private val repositories: RepositoryRepository,
    private val participations: ParticipationRepository,
    private val testCases: TestCaseRepository,
    private val assignments: AssignmentApi,
    private val events: DomainEvents,
    private val logs: BuildLogs,
    private val transaction: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Stores the result of a finished job and grades the submission. The job is the latest of its submission. */
    @Transactional
    fun grade(submissionId: UUID, jobId: UUID, build: BuildProtocol.Result) {
        val submission = submissions.byId(submissionId)!!
        val repository = repositories.getOrThrow(submission.repositoryId)
        val exercise = exercises.getOrThrow(repository.exerciseId)
        submission.participationId?.let(::lock)

        val reported = build.tests.take(BuildProtocol.MAX_TESTS).groupBy { testName(it.name) }
        val built = build.outcome == BuildProtocol.Outcome.SUCCEEDED
        val isSolution = repository.kind == ProgrammingRepositoryKind.SOLUTION
        if (isSolution && built) syncTestCases(exercise, reported.keys)
        val active = testCases.findByExerciseIdOrderByName(exercise.id).filter { it.active }

        val resultId = UUID.randomUUID()
        jdbc.sql("insert into programming.result (id, submission_id, job_id, build_failed, graded_at) values (:id, :submission, :job, :failed, :now)")
            .param("id", resultId).param("submission", submissionId).param("job", jobId).param("failed", !built).param("now", now()).update()
        batch.batchUpdate(
            """insert into programming.test_result (result_id, test_case_id, outcome, message, duration_ms)
               values (:result, :test, :outcome, :message, :duration)""",
            active.map { test ->
                val runs = reported[test.name].orEmpty().takeIf { built }.orEmpty()
                MapSqlParameterSource().addValue("result", resultId).addValue("test", test.id).addValue("outcome", outcome(runs).name)
                    .addValue("message", runs.singleOrNull()?.message?.take(BuildProtocol.MAX_MESSAGE_LENGTH)?.storable())
                    .addValue("duration", runs.singleOrNull()?.durationMs)
            }.toTypedArray(),
        )
        logs.store(jobId, build)
        jdbc.sql("update programming.submission set result_id = :result where id = :id").param("result", resultId).param("id", submissionId).update()

        if (isSolution && !exercise.ready) {
            val counting = active.filter { it.visibility != TestVisibility.NEVER }
            exercise.ready = counting.isNotEmpty() && counting.all { outcome(reported[it.name].orEmpty()) == TestOutcome.PASSED }
        }
        if (isSolution) return regrade(exercise) // the list of tests may have changed
        recalculate(exercise.id, submission.participationId)
        submission.participationId?.let { report(exercise, listOf(participations.getOrThrow(it))) }
    }

    private fun outcome(runs: List<BuildProtocol.Test>) = when {
        runs.size > 1 -> TestOutcome.DUPLICATE // two results for one test: at least one of them does not come from the test
        runs.isEmpty() -> TestOutcome.NOT_RUN
        else -> when (runs.single().outcome) {
            BuildProtocol.TestOutcome.PASSED -> TestOutcome.PASSED
            BuildProtocol.TestOutcome.FAILED -> TestOutcome.FAILED
            BuildProtocol.TestOutcome.SKIPPED -> TestOutcome.NOT_RUN
        }
    }

    /**
     * The solution decides which tests exist, so a student cannot add any. Where some are hidden, a new one is hidden too until
     * staff decide: it may be a hidden one with a new name.
     */
    private fun syncTestCases(exercise: ExerciseEntity, names: Set<String>) {
        val known = testCases.findByExerciseIdOrderByName(exercise.id)
        known.forEach { it.active = it.name in names }
        val visibility = if (showsAllResults(exercise, known)) TestVisibility.ALWAYS else TestVisibility.AFTER_DUE_DATE
        testCases.saveAll((names - known.map { it.name }.toSet()).map { TestCaseEntity(UUID.randomUUID(), exercise.id, it, visibility = visibility) })
        testCases.flush()
    }

    private fun testName(name: String): String {
        val clean = name.storable()
        if (clean.length <= MAX_NAME) return clean
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(clean.toByteArray())).take(12)
        return clean.take(MAX_NAME - 13) + "~" + hash
    }

    /**
     * Works out the credits of all submissions of a participation or exercise from the stored test results. Both numbers are
     * shares of the same total, so no result goes down when the hidden tests are shown.
     */
    fun recalculate(exerciseId: UUID, participationId: UUID?) {
        exercises.flush()
        val selection = if (participationId == null) "rp.exercise_id = :exercise" else "s.participation_id = :participation"
        val sql = """
            with total as (
                select sum(weight) as weight from programming.test_case where exercise_id = :exercise and active and visibility <> 'NEVER'
            ), numbered as (
                select s.id, s.result_id, case when s.participation_id is null then 0 else
                       count(*) filter (where s.result_id is not null or j.state not in ('SUPERSEDED', 'CANCELLED', 'ERROR'))
                           over (partition by s.repository_id order by s.pushed_at, s.id) end as number
                from programming.submission s
                join programming.repository rp on rp.id = s.repository_id
                join programming.build_job j on j.id = s.job_id
                where $selection
            ), points as (
                select n.result_id, n.number,
                       sum(t.weight) filter (where tr.outcome = 'PASSED' and t.active and t.visibility = 'ALWAYS') as visible,
                       sum(t.weight) filter (where tr.outcome = 'PASSED' and t.active and t.visibility <> 'NEVER') as complete
                from numbered n
                left join programming.test_result tr on tr.result_id = n.result_id
                left join programming.test_case t on t.id = tr.test_case_id
                where n.result_id is not null
                group by n.result_id, n.number
            )
            update programming.result r set
                credits_visible = coalesce(e.total_credits * p.visible / nullif(total.weight, 0), 0),
                credits_full = coalesce(e.total_credits * p.complete / nullif(total.weight, 0), 0),
                penalty = case when e.policy = 'PENALTY' then greatest(0, p.number - e.policy_limit) * coalesce(e.policy_penalty, 0) else 0 end
            from points p, total, programming.exercise e
            where r.id = p.result_id and e.assessment_id = :exercise"""
        val statement = jdbc.sql(sql).param("exercise", exerciseId)
        (if (participationId == null) statement else statement.param("participation", participationId)).update()
    }

    /** Regrades everything after tests, weights, visibility, total credits, policy or scoring changed. The caller has locked the exercise. */
    fun regrade(exercise: ExerciseEntity) {
        recalculate(exercise.id, null)
        report(exercise, participations.findByExerciseId(exercise.id))
    }

    /** Shows the results of AFTER_DUE_DATE tests once nobody can hand in any more and all builds are done. */
    fun releaseDueResults() = dueForRelease().forEach { id ->
        try {
            transaction.executeWithoutResult {
                jdbc.lockExercise(id)
                if (dueForRelease().contains(id)) {
                    val exercise = exercises.getOrThrow(id)
                    exercise.resultsReleasedAt = now()
                    regrade(exercise)
                }
            }
        } catch (e: Exception) {
            log.error("Could not release the results of exercise {}", id, e)
        }
    }

    private fun dueForRelease(): List<UUID> =
        jdbc.sql(
            """select e.assessment_id from programming.exercise e
               where e.results_released_at is null and e.due_date <= now()
                 and exists (select 1 from programming.test_case t where t.exercise_id = e.assessment_id and t.visibility = 'AFTER_DUE_DATE')
                 and not exists (select 1 from programming.participation p where p.exercise_id = e.assessment_id and p.due_date_override > now())
                 and not exists (select 1 from programming.build_job j join programming.submission s on s.id = j.submission_id
                                 join programming.participation p on p.id = s.participation_id
                                 where p.exercise_id = e.assessment_id and j.state in ('QUEUED', 'RUNNING'))""",
        ).query { row, _ -> row.uuid("assessment_id")!! }.list()

    /** Tells the assignment module and, as progress, all others about credits that changed. */
    private fun report(exercise: ExerciseEntity, changed: List<ParticipationEntity>) {
        val tests = testCases.findByExerciseIdOrderByName(exercise.id)
        val showsAll = showsAllResults(exercise, tests)
        val required by lazy { assignments.assignment(exercise.id)?.requiredPercentage ?: DEFAULT_REQUIRED_PERCENTAGE }
        val rows = submissions.ofParticipations(changed.map { it.id })
        for (participation in changed) {
            val submission = counted(exercise, rows[participation.id].orEmpty(), showsAll) ?: continue
            val result = submission.result!!
            val credits = result.credits(full = showsAll)
            if (participation.reportedCredits != credits) {
                assignments.upsertCodeGrading(CodeGrading(exercise.id, participation.userId, credits, result.gradedAt))
                participation.reportedCredits = credits
            }
            // One success marks a content as learned for good, so nothing is published while hidden tests can still change it.
            // a share, so that a new number of total credits alone is no progress
            val correctness = (credits / exercise.totalCredits).coerceIn(0.0, 1.0)
            if (showsAll && participation.progressCorrectness.let { it == null || abs(it - correctness) > ROUNDING }) {
                events.publish(
                    ContentProgressedEvent(
                        userId = participation.userId,
                        contentId = exercise.id,
                        success = correctness + ROUNDING >= required,
                        correctness = correctness,
                        responses = itemResponses(tests, result.id),
                        contentType = ContentProgressedEvent.ContentType.PROGRAMMING,
                    ),
                )
                participation.progressCorrectness = correctness
            }
        }
    }

    private fun itemResponses(tests: List<TestCaseEntity>, resultId: UUID): List<ContentProgressedEvent.Response> {
        val withItem = tests.filter { it.active && it.itemId != null && it.visibility != TestVisibility.NEVER && it.weight > 0 }
        if (withItem.isEmpty()) return emptyList()
        val passed = jdbc.sql("select test_case_id from programming.test_result where result_id = :id and outcome = 'PASSED'")
            .param("id", resultId).query(UUID::class.java).set()
        return withItem.groupBy { it.itemId!! }.map { (item, group) ->
            ContentProgressedEvent.Response(item, (group.filter { it.id in passed }.sumOf { it.weight } / group.sumOf { it.weight }).toFloat())
        }
    }

    private fun lock(participationId: UUID) {
        jdbc.sql("select id from programming.participation where id = :id for update").param("id", participationId).query(UUID::class.java).single()
    }

    companion object {
        /** [tests] with those that the last solution did not report: a hidden test that is missing now may come back and change the credits. */
        fun showsAllResults(exercise: ExerciseEntity, tests: List<TestCaseEntity>) =
            exercise.resultsReleasedAt != null || tests.none { it.visibility == TestVisibility.AFTER_DUE_DATE }

        /**
         * The submission whose result counts; [newestFirst] as from the store. Until all results are shown, the choice of the
         * best one uses only what students can see: otherwise it would tell them about the hidden tests.
         */
        fun counted(exercise: ExerciseEntity, newestFirst: List<SubmissionRow>, showsAll: Boolean): SubmissionRow? {
            val graded = newestFirst.filter { it.result != null }
            return when (exercise.scoring) {
                ProgrammingScoring.LATEST -> graded.firstOrNull()
                ProgrammingScoring.BEST -> graded.maxByOrNull { it.result!!.credits(full = showsAll) }
            }
        }
    }
}
