package de.unistuttgart.iste.meitrex.programming.grading

import de.unistuttgart.iste.meitrex.contracts.assignment.AssignmentApi
import de.unistuttgart.iste.meitrex.contracts.assignment.CodeGrading
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.GradeNotifications
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.BuildState
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingScoring
import de.unistuttgart.iste.meitrex.generated.dto.TestOutcome
import de.unistuttgart.iste.meitrex.generated.dto.TestVisibility
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.programming.build.BuildConfig
import de.unistuttgart.iste.meitrex.programming.build.BuildPriority
import de.unistuttgart.iste.meitrex.programming.build.SubmissionRow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.build.TestScope
import de.unistuttgart.iste.meitrex.programming.build.uuid
import de.unistuttgart.iste.meitrex.programming.exercise.BuildStatusStream
import de.unistuttgart.iste.meitrex.programming.exercise.PushService
import de.unistuttgart.iste.meitrex.programming.json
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
import tools.jackson.module.kotlin.readValue
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import kotlin.math.abs

private const val MAX_NAME = 255
private const val DEFAULT_REQUIRED_PERCENTAGE = 0.5
private const val ROUNDING = 1e-9
private val RETRY_RELEASE = Duration.ofHours(1)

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
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val events: DomainEvents,
    private val logs: BuildLogs,
    private val pushes: PushService,
    private val status: BuildStatusStream,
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

        val (testsSha, config, priority) = jdbc.sql("select tests_sha, config, priority from programming.build_job where id = :id").param("id", jobId)
            .query { row, _ -> Triple(row.getString("tests_sha"), json.readValue<BuildConfig>(row.getString("config")), row.getInt("priority")) }.single()

        val tests = build.tests.take(BuildProtocol.MAX_TESTS).map { it.copy(name = testName(it.name)) }
        val reported = tests.groupBy { it.name }
        val built = build.outcome == BuildProtocol.Outcome.SUCCEEDED
        val isSolution = repository.kind == ProgrammingRepositoryKind.SOLUTION
        if (isSolution && built) syncTestCases(exercise, reported.keys, build.hiddenTests.map(::testName).toSet())
        val known = testCases.findByExerciseIdOrderByName(exercise.id)
        val active = known.filter { it.active }
        val usual = if (isSolution) null else usualResult(exercise)
        val isBuiltWithTestsOfSolution = usual?.testsSha == testsSha
        val held = if (config.scope == TestScope.VISIBLE) active.filter { it.heldBack || it.name in config.heldBack }.map { it.name }.toSet() else emptySet()
        // what students have seen already does not change at the release, also if the hidden tests do not even compile with their code
        val before = submission.result?.takeIf { config.scope == TestScope.RELEASE && !it.buildFailed }
        val kept = before?.let { keptOutcomes(it.id) }.orEmpty()
        val suspicions = suspicions(
            build.copy(tests = tests), config.phases.filter { it.resultPaths.isNotEmpty() }.map { it.name }.toSet(), active.map { it.name }.toSet() - held,
            held, known.map { it.name }.toSet().takeIf { isSolution || isBuiltWithTestsOfSolution },
        ).without(usual?.suspicions.orEmpty()).let { found -> (before?.suspicions.orEmpty() + found).distinct() }

        val resultId = UUID.randomUUID()
        jdbc.sql(
            """insert into programming.result (id, submission_id, job_id, build_failed, graded_at, held_back, suspicions)
               values (:id, :submission, :job, :failed, :now, :held, :suspicions)""",
        ).param("id", resultId).param("submission", submissionId).param("job", jobId).param("failed", !built && before == null).param("now", now())
            .param("held", config.scope == TestScope.VISIBLE).param("suspicions", suspicions.ifEmpty { null }?.let(json::writeValueAsString)?.storable()).update()
        batch.batchUpdate(
            """insert into programming.test_result (result_id, test_case_id, outcome, message, duration_ms)
               values (:result, :test, :outcome, :message, :duration)""",
            active.map { test ->
                val runs = reported[test.name].orEmpty().takeIf { built }.orEmpty()
                val isHeldBack = test.name in held && (runs.isEmpty() || isBuiltWithTestsOfSolution)
                val row = kept[test.id].takeIf { !test.heldBack }
                    ?: if (isHeldBack) TestRow(TestOutcome.HELD_BACK) else runs.singleOrNull().let { TestRow(outcome(runs), it?.message, it?.durationMs) }
                MapSqlParameterSource().addValue("result", resultId).addValue("test", test.id).addValue("outcome", row.outcome.name)
                    .addValue("message", row.message?.take(BuildProtocol.MAX_MESSAGE_LENGTH)?.storable()).addValue("duration", row.durationMs)
            }.toTypedArray(),
        )
        logs.store(jobId, build)
        jdbc.sql("update programming.submission set result_id = :result where id = :id").param("result", resultId).param("id", submissionId).update()

        if (isSolution && !exercise.ready) {
            val counting = active.filter { it.visibility != TestVisibility.NEVER }
            exercise.ready = counting.isNotEmpty() && counting.all { outcome(reported[it.name].orEmpty()) == TestOutcome.PASSED }
        }
        if (isSolution) {
            if (built) repeatEarlierBuilds(exercise, testsSha)
            return regrade(exercise) // the list of tests may have changed
        }
        recalculate(exercise.id, submission.participationId)
        // who has pushed looks at the result anyway
        val news = if (priority == BuildPriority.REBUILD.value) News.OTHER_POINTS else News.NONE
        submission.participationId?.let { report(exercise, listOf(participations.getOrThrow(it)), news) }
        // staff changed the tests meanwhile, and the solution was faster: this build knows nothing of the new ones
        val testsNow = usual?.testsSha?.takeIf { it == repositories.findByExerciseIdAndKind(exercise.id, ProgrammingRepositoryKind.TESTS).headSha }
        if (testsNow != null && testsNow != testsSha) pushes.repeat(exercise, submission, BuildPriority.STUDENT)
    }

    /**
     * A build with new tests that was faster than that of the solution could not store what the solution had not shown yet.
     * It runs once more. Then every test has an outcome, so this comes to an end.
     */
    private fun repeatEarlierBuilds(exercise: ExerciseEntity, testsSha: String) = jdbc.sql(
        """select s.id from programming.submission s join programming.repository rp on rp.id = s.repository_id
           join programming.result r on r.id = s.result_id join programming.build_job built on built.id = r.job_id
           join programming.build_job latest on latest.id = s.job_id
           where rp.exercise_id = :exercise and built.tests_sha = :tests and not r.build_failed and latest.state not in ('QUEUED', 'RUNNING')
             and (rp.kind = 'STUDENT' or rp.kind = 'TEMPLATE' and s.commit_sha = rp.head_sha)
             and exists (select 1 from programming.test_case t where t.exercise_id = :exercise and t.active and not (t.held_back and r.held_back)
                         and not exists (select 1 from programming.test_result tr where tr.result_id = r.id and tr.test_case_id = t.id))""",
    ).param("exercise", exercise.id).param("tests", testsSha).query(UUID::class.java).list().forEach {
        val submission = submissions.byId(it!!)!!
        pushes.repeat(exercise, submission, if (submission.participationId == null) BuildPriority.STAFF else BuildPriority.REBUILD)
    }

    private class TestRow(val outcome: TestOutcome, val message: String? = null, val durationMs: Int? = null)

    private fun keptOutcomes(resultId: UUID): Map<UUID, TestRow> =
        jdbc.sql("select test_case_id, outcome, message, duration_ms from programming.test_result where result_id = :id and outcome <> 'HELD_BACK'").param("id", resultId)
            .query { row, _ -> row.uuid("test_case_id")!! to TestRow(TestOutcome.valueOf(row.getString("outcome")), row.getString("message"), row.getObject("duration_ms") as Int?) }
            .list().toMap()

    private class UsualResult(val testsSha: String, val suspicions: List<Suspicion>)

    /** The result that defined the list of tests. */
    private fun usualResult(exercise: ExerciseEntity): UsualResult? = jdbc.sql(
        """select j.tests_sha, r.suspicions from programming.result r join programming.build_job j on j.id = r.job_id
           join programming.submission s on s.id = r.submission_id join programming.repository rp on rp.id = s.repository_id
           where rp.exercise_id = :exercise and rp.kind = 'SOLUTION' and not r.build_failed order by r.graded_at desc limit 1""",
    ).param("exercise", exercise.id).query { row, _ -> UsualResult(row.getString("tests_sha"), readSuspicions(row.getString("suspicions"))) }.optional().orElse(null)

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
     * The solution decides which tests exist, so a student cannot add any. Where a hidden one lies outside of the directory for
     * hidden tests, a new one is hidden too until staff decide: it may be a hidden one with a new name.
     */
    private fun syncTestCases(exercise: ExerciseEntity, names: Set<String>, heldBack: Set<String>) {
        val known = testCases.findByExerciseIdOrderByName(exercise.id)
        known.forEach {
            it.active = it.name in names
            if (it.active) it.heldBack = it.name in heldBack
        }
        val showsAll = exercise.resultsReleasedAt != null || known.none { it.visibility == TestVisibility.AFTER_DUE_DATE && !it.heldBack }
        val visibility = if (showsAll) TestVisibility.ALWAYS else TestVisibility.AFTER_DUE_DATE
        testCases.saveAll((names - known.map { it.name }.toSet()).map { TestCaseEntity(UUID.randomUUID(), exercise.id, it, visibility = visibility, heldBack = it in heldBack) })
        testCases.flush()
        hideHeldBackTests(exercise)
    }

    /** What does not run before the release cannot be shown before. Returns whether anything changed. */
    fun hideHeldBackTests(exercise: ExerciseEntity): Boolean {
        if (!exercise.holdsBackTests) return false
        val shown = testCases.findByExerciseIdOrderByName(exercise.id).filter { it.heldBack && it.visibility == TestVisibility.ALWAYS }
        shown.forEach { it.visibility = TestVisibility.AFTER_DUE_DATE }
        testCases.flush()
        return shown.isNotEmpty()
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
    fun regrade(exercise: ExerciseEntity) = regrade(exercise, News.OTHER_POINTS)

    private fun regrade(exercise: ExerciseEntity, news: News) {
        recalculate(exercise.id, null)
        report(exercise, participations.findByExerciseId(exercise.id), news)
    }

    /**
     * Shows the results of AFTER_DUE_DATE tests once nobody can hand in any more and all builds are done. Tests that were held
     * back until now run first, for the submission that counts.
     */
    fun releaseDueResults() = dueForRelease().forEach { id ->
        try {
            transaction.executeWithoutResult {
                jdbc.lockExercise(id)
                if (dueForRelease().contains(id)) {
                    val exercise = exercises.getOrThrow(id)
                    if (runHeldBackTests(exercise)) {
                        exercise.resultsReleasedAt = now()
                        regrade(exercise, News.RELEASE)
                        countedHandIns(exercise).forEach { status.changed(it.id) } // for pages that are open
                    }
                }
            }
        } catch (e: Exception) {
            log.error("Could not release the results of exercise {}", id, e)
        }
    }

    /** Queues builds with all tests for the submissions that count and need one. True if none does. */
    private fun runHeldBackTests(exercise: ExerciseEntity): Boolean {
        val incomplete = withoutHiddenTests(exercise)
        build(exercise, incomplete, TestScope.RELEASE)
        return incomplete.isEmpty()
    }

    /** A system error is no reason to take points away, so there is another attempt. */
    private fun build(exercise: ExerciseEntity, incomplete: List<SubmissionRow>, scope: TestScope?) = incomplete
        .filter { !it.isOpen && (it.state != BuildState.ERROR || it.finishedAt?.isBefore(now() - RETRY_RELEASE) != false) }
        .forEach { pushes.rebuild(exercise, it, BuildPriority.REBUILD, scope) }

    /**
     * Queues builds for the submissions that count and lack the result of a test that is not held back any more: staff gave up
     * the directory or the due date, or moved the test out of the directory and show it.
     */
    fun completeResults(exercise: ExerciseEntity) =
        if (exercise.holdsBackTests) build(exercise, withoutHiddenTests(exercise, onlyShown = true), scope = null)
        else build(exercise, withoutHiddenTests(exercise), TestScope.RELEASE)

    /** The same for all exercises: a build may have failed, or was running already when staff made the change. */
    fun completeResults() = jdbc.sql(
        """select e.assessment_id from programming.exercise e where e.results_released_at is null and exists (
               select 1 from programming.test_case t where t.exercise_id = e.assessment_id and t.active
                 and (e.hidden_tests is null or e.due_date is null or not t.held_back and t.visibility = 'ALWAYS')
                 and exists (select 1 from programming.test_result tr where tr.test_case_id = t.id and tr.outcome = 'HELD_BACK'))""",
    ).query { row, _ -> row.uuid("assessment_id")!! }.list().forEach { id ->
        try {
            transaction.executeWithoutResult {
                jdbc.lockExercise(id)
                exercises.findById(id).ifPresent { if (it.resultsReleasedAt == null) completeResults(it) }
            }
        } catch (e: Exception) {
            log.error("Could not complete the results of exercise {}", id, e)
        }
    }

    /** The submissions that count and have no result yet for a test that was held back. Code that did not even build before is left alone. */
    private fun withoutHiddenTests(exercise: ExerciseEntity, onlyShown: Boolean = false): List<SubmissionRow> {
        exercises.flush()
        val counted = countedHandIns(exercise).filter { !it.result!!.buildFailed }
        if (counted.isEmpty()) return emptyList()
        val incomplete = jdbc.sql(
            """select r.id from programming.result r where r.id in (:ids) and exists (
                   select 1 from programming.test_case t left join programming.test_result tr on tr.test_case_id = t.id and tr.result_id = r.id
                   where t.exercise_id = :exercise and t.active and (tr.outcome = 'HELD_BACK' or t.held_back and (r.held_back or tr.outcome is null))
                     and (not :onlyShown or not t.held_back and t.visibility = 'ALWAYS'))""",
        ).param("ids", counted.map { it.result!!.id }).param("exercise", exercise.id).param("onlyShown", onlyShown).query(UUID::class.java).set()
        return counted.filter { it.result!!.id in incomplete }
    }

    /** What counts for each student until the release. */
    private fun countedHandIns(exercise: ExerciseEntity) = submissions.ofParticipations(participations.findByExerciseId(exercise.id).map { it.id }).values
        .mapNotNull { counted(exercise, it, showsAll = false) }

    private fun dueForRelease(): List<UUID> =
        jdbc.sql(
            """select e.assessment_id from programming.exercise e
               where e.results_released_at is null and e.due_date <= now()
                 and exists (select 1 from programming.test_case t where t.exercise_id = e.assessment_id
                             and (t.visibility = 'AFTER_DUE_DATE' or t.active and t.held_back and e.hidden_tests is not null))
                 and not exists (select 1 from programming.participation p where p.exercise_id = e.assessment_id and p.due_date_override > now())
                 and not exists (select 1 from programming.build_job j join programming.submission s on s.id = j.submission_id
                                 join programming.participation p on p.id = s.participation_id
                                 where p.exercise_id = e.assessment_id and j.state in ('QUEUED', 'RUNNING'))""",
        ).query { row, _ -> row.uuid("assessment_id")!! }.list()

    /** What students are notified of: nothing, points that are not what they were, or that the hidden tests are shown now. */
    private enum class News { NONE, OTHER_POINTS, RELEASE }

    /** Tells the assignment module and, as progress, all others about credits that changed. */
    private fun report(exercise: ExerciseEntity, changed: List<ParticipationEntity>, news: News) {
        val toTell = mutableListOf<UUID>()
        val tests = testCases.findByExerciseIdOrderByName(exercise.id)
        val showsAll = showsAllResults(exercise, tests)
        val required by lazy { assignments.assignment(exercise.id)?.requiredPercentage ?: DEFAULT_REQUIRED_PERCENTAGE }
        val rows = submissions.ofParticipations(changed.map { it.id })
        for (participation in changed) {
            val submission = counted(exercise, rows[participation.id].orEmpty(), showsAll) ?: continue
            val result = submission.result!!
            val credits = result.credits(full = showsAll)
            val before = participation.reportedCredits
            if (news == News.RELEASE || news == News.OTHER_POINTS && before != null && abs(before - credits) > ROUNDING) toTell += participation.userId
            if (before != credits) {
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
        tellStudents(exercise, toTell, news)
    }

    /** Not staff, who try out the exercise and cause the changes themselves. */
    private fun tellStudents(exercise: ExerciseEntity, userIds: List<UUID>, news: News) {
        if (userIds.isEmpty()) return
        val students = courses.membershipsInCourse(exercise.courseId).filter { it.role == UserRoleInCourse.STUDENT }.map { it.userId }.toSet()
        val toTell = userIds.filter { it in students }.ifEmpty { return }
        val name = contents.contentsByIds(listOf(exercise.id)).firstOrNull()?.metadata?.name ?: return
        val notifications = GradeNotifications(exercise.courseId, exercise.id, name, "/courses/${exercise.courseId}/assignment/${exercise.id}#results")
        events.publish(
            if (news == News.RELEASE) notifications.notification("Final result", toTell, "The results of the hidden tests are shown now.")
            else notifications.changed(toTell),
        )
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
         * best one uses only what students can see: otherwise it would tell them about the hidden tests. After it, submissions
         * that were not built with the hidden tests cannot be compared; only the best one before was.
         */
        fun counted(exercise: ExerciseEntity, newestFirst: List<SubmissionRow>, showsAll: Boolean): SubmissionRow? {
            val graded = newestFirst.filter { it.result != null }
            return when (exercise.scoring) {
                ProgrammingScoring.LATEST -> graded.firstOrNull()
                ProgrammingScoring.BEST -> graded.filter { exercise.resultsReleasedAt == null || !it.result!!.heldBack }.ifEmpty { graded }
                    .maxByOrNull { it.result!!.credits(full = showsAll) }
            }
        }
    }
}
