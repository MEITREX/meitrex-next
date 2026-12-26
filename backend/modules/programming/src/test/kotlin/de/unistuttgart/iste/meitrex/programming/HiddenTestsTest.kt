package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol.Outcome
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol.PhaseResult
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.programming.build.BuildPriority
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.OffsetDateTime
import java.util.UUID
import java.util.zip.ZipInputStream

/** Tests that are not in the container of a student's build before the release, and signs of manipulated results. */
class HiddenTestsTest(@Autowired private val grading: GradingService) : ProgrammingTest() {
    private var pushes = 0
    private val due get() = """dueDate: "${OffsetDateTime.now().plusHours(1)}""""

    private fun Git.submit(): String = commit("src/work.txt" to "version ${++pushes}").also { check(push().exitCode == 0) }

    private fun cloneOf(started: Started) = Git.clone(url(started.repository, token(started.repository)))

    private fun lastInQueue(jobs: String = "true") = jdbc.sql("update programming.build_job set priority = 100 where state = 'QUEUED' and $jobs").update()

    /** The names of files that the next job gets; the job goes on running. */
    private fun claimWithFiles(): Pair<BuildProtocol.Job, Set<String>> {
        val job = queue.claim("test")!!
        val zip = ByteArrayOutputStream().also { queue.writeInput(job.jobId, job.leaseToken, it) }
        return job to ZipInputStream(ByteArrayInputStream(zip.toByteArray())).use { input -> generateSequence { input.nextEntry }.map { it.name }.toSet() }
    }

    private fun finish(job: BuildProtocol.Job, passed: List<String>, hidden: List<String> = emptyList()) = queue.finish(
        job.jobId, job.leaseToken,
        BuildProtocol.Result(Outcome.SUCCEEDED, listOf(PhaseResult("test", 0, 1, "")), passed.map { BuildProtocol.Test(it, BuildProtocol.TestOutcome.PASSED, null, 1) }, false, hiddenTests = hidden),
    )

    private fun endOfTime() = jdbc.sql("update programming.exercise set due_date = now() - interval '1 minute'").update()

    private fun isReleased() = jdbc.sql("select results_released_at is not null from programming.exercise").query(Boolean::class.java).single()

    private fun openJobs() = jdbc.sql("select count(*) from programming.build_job where state = 'QUEUED'").query(Int::class.java).single()

    /** Name of a test to its outcome. */
    private fun outcomes(exercise: UUID, isStaff: Boolean = false): Map<String, String> {
        val path = if (isStaff) "$EXERCISE.setup.participations[0].counted.result" else "$EXERCISE.myParticipation.counted.result"
        val fields = "counted { result { tests { outcome testCase { name } } } }"
        val response = exercise(exercise, if (isStaff) "setup { participations { $fields } }" else "myParticipation { $fields }", if (isStaff) tutor else student)
        val names = response.path("$path.tests[*].testCase.name").entityList(String::class.java).get()
        return names.zip(response.path("$path.tests[*].outcome").entityList(String::class.java).get()).toMap()
    }

    private val hiddenFile = "test/hidden/BinarySearchHiddenTest.java"

    @Test
    fun `hidden tests reach a container only at the release`() {
        val exercise = createExercise(extra = due)
        val (solution, solutionFiles) = claimWithFiles()
        assertThat(solutionFiles).contains(hiddenFile)
        assertThat(solution.hiddenTests).isEqualTo("test/hidden")
        finish(solution, listOf("a", "b", "h"), hidden = listOf("h"))
        val (template, _) = claimWithFiles()
        assertThat(template.hiddenTests).isNull()
        finish(template, emptyList())
        exercise(exercise, "setup { hiddenTests testCases { name visibility heldBack } }", tutor)
            .path("$EXERCISE.setup.testCases[*].visibility").entityList(String::class.java).containsExactly("ALWAYS", "ALWAYS", "AFTER_DUE_DATE")
            .path("$EXERCISE.setup.testCases[*].heldBack").entityList(Boolean::class.java).containsExactly(false, false, true)

        cloneOf(start(exercise)).submit()
        val (first, files) = claimWithFiles()
        assertThat(files).contains("test/grading/BinarySearchTest.java", "assignment/src/work.txt").noneMatch { "hidden" in it.lowercase() }
        assertThat(first.hiddenTests).isNull()
        finish(first, listOf("a", "b"))

        assertThat(outcomes(exercise)).isEqualTo(mapOf("a" to "PASSED", "b" to "PASSED"))
        assertThat(outcomes(exercise, isStaff = true)).isEqualTo(mapOf("a" to "PASSED", "b" to "PASSED", "h" to "HELD_BACK"))
        val shown = "counted { result { credits maxCredits unreleasedTests } }"
        for ((path, answer) in listOf(
            "myParticipation" to exercise(exercise, "myParticipation { $shown }"),
            "setup.participations[0]" to exercise(exercise, "setup { participations { $shown } }", tutor),
        )) {
            answer.path("$EXERCISE.$path.counted.result.credits").entity(Double::class.java).satisfies { assertThat(it).isBetween(5.3, 5.4) }
                .path("$EXERCISE.$path.counted.result.maxCredits").entity(Double::class.java).satisfies { assertThat(it).isBetween(5.3, 5.4) }
                .path("$EXERCISE.$path.counted.result.unreleasedTests").entity(Int::class.java).isEqualTo(1)
        }

        grading.releaseDueResults()
        assertThat(openJobs()).describedAs("not due yet").isZero()
        endOfTime()
        grading.releaseDueResults()
        assertThat(isReleased()).describedAs("only after the build").isFalse()
        val (last, lastFiles) = claimWithFiles()
        assertThat(lastFiles).contains(hiddenFile)
        grading.releaseDueResults()
        assertThat(isReleased()).describedAs("a build is running").isFalse()
        finish(last, listOf("b", "h"))
        assertThat(outcomes(exercise)).describedAs("students still wait").doesNotContainKey("h")
        assertThat(events.of<ContentProgressedEvent>()).isEmpty()
        grading.releaseDueResults()
        assertThat(isReleased()).isTrue()
        assertThat(outcomes(exercise)).describedAs("what was shown stays").isEqualTo(mapOf("a" to "PASSED", "b" to "PASSED", "h" to "PASSED"))
        assertThat(gradings.last().achievedCredits).isEqualTo(8.0)
        assertThat(events.of<ContentProgressedEvent>().single().correctness).isEqualTo(1.0)
        grading.releaseDueResults()
        assertThat(openJobs()).isZero()
    }

    @Test
    fun `code that does not compile with the hidden tests keeps the points of the others`() {
        val exercise = readyExercise("a", "h", extra = due, hidden = listOf("h"))
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a"))
        endOfTime()
        grading.releaseDueResults()
        finishBuild(outcome = Outcome.BUILD_FAILED, phases = listOf(PhaseResult("compile-tests", 1, 1, "BinarySearchHiddenTest.java: cannot find symbol")))
        grading.releaseDueResults()
        assertThat(isReleased()).isTrue()
        assertThat(outcomes(exercise)).isEqualTo(mapOf("a" to "PASSED", "h" to "NOT_RUN"))
        assertThat(gradings.last().achievedCredits).isEqualTo(4.0)
        exercise(exercise, "myParticipation { counted { result { buildFailed log } } }")
            .path("$EXERCISE.myParticipation.counted.result.buildFailed").entity(Boolean::class.java).isEqualTo(false)
            .path("$EXERCISE.myParticipation.counted.result.log").entity(String::class.java).satisfies { assertThat(it).doesNotContain("Hidden") }
    }

    @Test
    fun `a system error delays the release`() {
        val exercise = readyExercise("a", "h", extra = due, hidden = listOf("h"))
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a"))
        endOfTime()
        grading.releaseDueResults()
        val job = queue.claim("test")!!
        queue.fail(job.jobId, job.leaseToken, BuildProtocol.Failure("no such image", retryable = false))
        grading.releaseDueResults()
        assertThat(isReleased()).describedAs("nobody loses points because of a system error").isFalse()
        assertThat(openJobs()).describedAs("not every minute").isZero()
        jdbc.sql("update programming.build_job set finished_at = finished_at - interval '2 hours' where state = 'ERROR'").update()
        grading.releaseDueResults()
        finishBuild(passed = listOf("a", "h"))
        grading.releaseDueResults()
        assertThat(isReleased()).isTrue()
        assertThat(gradings.last { it.studentId == student.id }.achievedCredits).isEqualTo(8.0)
    }

    @Test
    fun `a failed build is not repeated at the release`() {
        val exercise = readyExercise("a", "h", extra = due, hidden = listOf("h"))
        cloneOf(start(exercise)).submit()
        finishBuild(outcome = Outcome.BUILD_FAILED, phases = listOf(PhaseResult("compile", 1, 1, "error")))
        endOfTime()
        grading.releaseDueResults()
        assertThat(isReleased()).isTrue()
        assertThat(openJobs()).isZero()
    }

    @Test
    fun `the best hand-in is chosen by what students see, and only that one gets the hidden tests`() {
        val exercise = readyExercise("a", "b", "c", "h", extra = due, hidden = listOf("h"))
        update(exercise, "scoring: BEST").errors().verify()
        val git = cloneOf(start(exercise))
        git.submit()
        finishBuild(passed = listOf("a"), failed = listOf("b", "c"))
        val best = git.submit()
        finishBuild(passed = listOf("a", "b"), failed = listOf("c"))
        git.submit()
        finishBuild(failed = listOf("a", "b", "c"))
        endOfTime()
        grading.releaseDueResults()
        assertThat(openJobs()).isEqualTo(1)
        finishBuild(failed = listOf("a", "b", "c", "h"))
        grading.releaseDueResults()
        exercise(exercise, "myParticipation { counted { commitSha result { credits } } submissions { result { unreleasedTests tests { outcome } } } }")
            .path("$EXERCISE.myParticipation.counted.commitSha").entity(String::class.java).isEqualTo(best)
            .path("$EXERCISE.myParticipation.counted.result.credits").entity(Double::class.java).isEqualTo(4.0)
            .path("$EXERCISE.myParticipation.submissions[2].result.tests[*].outcome").entityList(String::class.java).containsExactly("PASSED", "FAILED", "FAILED", "HELD_BACK")
    }

    @Test
    fun `without a due date nothing is held back, and a new one hides what lies in the directory`() {
        val exercise = readyExercise("a", "h", hidden = listOf("h"))
        cloneOf(start(exercise)).submit()
        val (job, files) = claimWithFiles()
        assertThat(files).contains(hiddenFile)
        finish(job, listOf("a", "h"))
        assertThat(outcomes(exercise)).isEqualTo(mapOf("a" to "PASSED", "h" to "PASSED"))
        update(exercise, due).errors().verify()
        assertThat(outcomes(exercise)).isEqualTo(mapOf("a" to "PASSED"))
        val hidden = jdbc.sql("select id from programming.test_case where name = 'h'").query(UUID::class.java).single()
        fun show(visibility: String) = api.asUser(admin)
            .document("""mutation { updateProgrammingTestCases(assessmentId: "$exercise", input: [{ id: "$hidden", weight: 1, visibility: $visibility }]) { id } }""").execute()
        show("ALWAYS").errors().satisfy { assertThat(it.single().message).contains("test/hidden") }
        show("NEVER").errors().verify()
        endOfTime()
        grading.releaseDueResults()
        assertThat(isReleased()).describedAs("it has a result already").isTrue()
    }

    @Test
    fun `tests that only staff see run after the due date as well`() {
        val exercise = readyExercise("a", "h", extra = due, hidden = listOf("h"))
        configureTests(exercise, "h" to "weight: 1, visibility: NEVER")
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a"))
        assertThat(gradings.last().achievedCredits).isEqualTo(8.0)
        assertThat(events.of<ContentProgressedEvent>()).describedAs("nothing can change any more").hasSize(1)
        endOfTime()
        grading.releaseDueResults()
        finishBuild(passed = listOf("a"), failed = listOf("h"))
        grading.releaseDueResults()
        assertThat(outcomes(exercise, isStaff = true)).isEqualTo(mapOf("a" to "PASSED", "h" to "FAILED"))
        assertThat(outcomes(exercise)).isEqualTo(mapOf("a" to "PASSED"))
        assertThat(events.of<ContentProgressedEvent>()).hasSize(1)
    }

    @Test
    fun `when staff give up the directory, the hidden tests run at once`() {
        val exercise = readyExercise("a", "h", extra = due, hidden = listOf("h"))
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a"))
        update(exercise, """hiddenTests: "assignment/x"""").errors().satisfy { assertThat(it).isNotEmpty() }
        update(exercise, "hiddenTests: null").errors().verify()
        lastInQueue("priority = ${BuildPriority.REBUILD.value}")
        finishBuild(passed = listOf("a", "h")) // solution
        finishBuild(failed = listOf("a", "h")) // template
        val (job, files) = claimWithFiles()
        assertThat(files).contains(hiddenFile)
        finish(job, listOf("a", "h"))
        assertThat(outcomes(exercise, isStaff = true)).isEqualTo(mapOf("a" to "PASSED", "h" to "PASSED"))
        assertThat(outcomes(exercise)).describedAs("still shown after the due date").isEqualTo(mapOf("a" to "PASSED"))
        assertThat(openJobs()).isZero()
    }

    @Test
    fun `a hidden test added after the last hand-in runs at the release`() {
        val exercise = readyExercise("a", extra = due)
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a"))
        val tests = repository(exercise, ProgrammingRepositoryKind.TESTS)
        val git = Git.clone(url(tests, token(tests, admin)))
        git.commit("test/hidden/MoreTest.java" to "x")
        assertThat(git.push().exitCode).isZero()
        finishBuild(passed = listOf("a", "h"), hidden = listOf("h"))
        finishBuild()
        endOfTime()
        grading.releaseDueResults()
        finishBuild(passed = listOf("a", "h"))
        grading.releaseDueResults()
        assertThat(gradings.last().achievedCredits).isEqualTo(8.0)
    }

    /** The job ends with a system error, two hours ago. */
    private fun failBuild() {
        val job = queue.claim("test")!!
        queue.fail(job.jobId, job.leaseToken, BuildProtocol.Failure("no such image", retryable = false))
        jdbc.sql("update programming.build_job set finished_at = finished_at - interval '2 hours' where state = 'ERROR'").update()
    }

    @Test
    fun `a test that is not hidden any more costs nobody points until it has run`() {
        val exercise = readyExercise("a", "h", "i", extra = due, hidden = listOf("h", "i"))
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a"))
        val tests = repository(exercise, ProgrammingRepositoryKind.TESTS)
        Git.clone(url(tests, token(tests, admin))).let { it.commit("test/more.txt" to "x"); check(it.push().exitCode == 0) }
        finishBuild(passed = listOf("a", "h", "i"), hidden = listOf("i"))
        finishBuild(failed = listOf("a", "h", "i"))
        configureTests(exercise, "h" to "weight: 1, visibility: ALWAYS")
        fun assertPoints(credits: Double, max: Double, user: LoggedInUser) {
            val path = if (user == student) "myParticipation" else "setup.participations[0]"
            val fields = "counted { result { credits maxCredits unreleasedTests } }"
            exercise(exercise, if (user == student) "myParticipation { $fields }" else "setup { participations { $fields } }", user)
                .path("$EXERCISE.$path.counted.result.credits").entity(Double::class.java).satisfies { assertThat(it).isCloseTo(credits, within(0.01)) }
                .path("$EXERCISE.$path.counted.result.maxCredits").entity(Double::class.java).satisfies { assertThat(it).isCloseTo(max, within(0.01)) }
        }
        for (user in listOf(student, tutor)) assertPoints(8 / 3.0, 8 / 3.0, user)

        grading.completeResults()
        val (job, files) = claimWithFiles()
        assertThat(files).describedAs("the other one is still hidden").doesNotContain(hiddenFile)
        finish(job, listOf("a", "h"))
        for (user in listOf(student, tutor)) assertPoints(16 / 3.0, 16 / 3.0, user)
        grading.completeResults()
        assertThat(openJobs()).isZero()
    }

    @Test
    fun `results are completed when staff give up the directory, also after an error and for a build that was running`() {
        val exercise = readyExercise("a", "h", extra = due, hidden = listOf("h"))
        val git = cloneOf(start(exercise))
        git.submit()
        val running = queue.claim("test")!!
        update(exercise, "hiddenTests: null").errors().verify()
        finishBuild(passed = listOf("a", "h"))
        finishBuild(failed = listOf("a", "h"))
        finish(running, listOf("a"))
        grading.completeResults()
        failBuild()
        grading.completeResults()
        finishBuild(passed = listOf("a", "h"))
        assertThat(outcomes(exercise, isStaff = true)).isEqualTo(mapOf("a" to "PASSED", "h" to "PASSED"))
        grading.completeResults()
        assertThat(openJobs()).isZero()
    }

    @Test
    fun `an older hand-in that counts can be built again after a system error`() {
        val exercise = readyExercise("a", "b", "h", extra = due, hidden = listOf("h"))
        update(exercise, "scoring: BEST").errors().verify()
        val started = start(exercise)
        val git = cloneOf(started)
        val best = git.submit()
        finishBuild(passed = listOf("a", "b"))
        git.submit()
        finishBuild(passed = listOf("a"), failed = listOf("b"))
        endOfTime()
        grading.releaseDueResults()
        failBuild()
        api.asUser(tutor).document("""mutation { requestProgrammingBuild(repositoryId: "${started.repository}") { commitSha } }""").execute()
            .path("requestProgrammingBuild.commitSha").entity(String::class.java).isEqualTo(best)
        assertThat(openJobs()).isEqualTo(1)
        val (job, files) = claimWithFiles()
        assertThat(files).contains(hiddenFile)
        finish(job, listOf("h"))
        grading.releaseDueResults()
        assertThat(isReleased()).isTrue()
        assertThat(outcomes(exercise)).isEqualTo(mapOf("a" to "PASSED", "b" to "PASSED", "h" to "PASSED"))
    }

    // --- signs of manipulation ---

    private fun suspicions(exercise: UUID, user: LoggedInUser = tutor): List<String> {
        val fields = "counted { result { suspicions } }"
        return if (user == student) exercise(exercise, "myParticipation { $fields }", user).path("$EXERCISE.myParticipation.counted.result.suspicions").entityList(String::class.java).get()
        else exercise(exercise, "setup { participations { $fields } }", user).path("$EXERCISE.setup.participations[0].counted.result.suspicions").entityList(String::class.java).get()
    }

    private fun phases(exitCode: Int) = listOf(PhaseResult("compile", 0, 1, ""), PhaseResult("test", exitCode, 1, ""))

    @Test
    fun `staff see signs of manipulation, students never do, and the release keeps them`() {
        val exercise = createExercise(extra = due)
        finishBuild(passed = listOf("a", "h"), hidden = listOf("h"), phases = phases(0))
        finishBuild(failed = listOf("a", "h"), phases = phases(1))
        val git = cloneOf(start(exercise))
        git.submit()
        finishBuild(passed = listOf("a", "h", "invented"), phases = phases(1))
        assertThat(suspicions(exercise)).hasSize(3).anyMatch { "invented" in it }.anyMatch { "hidden tests" in it && ": h." in it }.anyMatch { "ended with an error" in it }
        assertThat(suspicions(exercise, student)).isEmpty()
        assertThat(outcomes(exercise, isStaff = true)).describedAs("an invented result does not count").containsEntry("h", "HELD_BACK")

        endOfTime()
        grading.releaseDueResults()
        finishBuild(passed = listOf("a", "h"), phases = phases(0))
        grading.releaseDueResults()
        assertThat(suspicions(exercise)).hasSize(3)
        assertThat(suspicions(exercise, student)).isEmpty()
    }

    @Test
    fun `what the solution does too, and results of other tests, are no signs`() {
        val exercise = createExercise()
        finishBuild(passed = listOf("a", "b", "b"), phases = phases(3))
        finishBuild(phases = phases(3))
        jdbc.sql("update programming.exercise set ready = true").update() // "b" cannot pass
        val git = cloneOf(start(exercise))
        git.submit()
        finishBuild(passed = listOf("a", "b", "b"), phases = phases(3))
        assertThat(suspicions(exercise)).isEmpty()
        git.submit()
        finishBuild(passed = listOf("a", "a", "b", "b"), phases = phases(3))
        assertThat(suspicions(exercise).single()).contains(": a.")

        // the tests change, and the build of a student comes before that of the solution
        val tests = repository(exercise, ProgrammingRepositoryKind.TESTS)
        Git.clone(url(tests, token(tests, admin))).let { it.commit("test/more.txt" to "x"); check(it.push().exitCode == 0) }
        lastInQueue()
        git.submit()
        finishBuild(passed = listOf("a", "b", "new"), phases = phases(3))
        assertThat(suspicions(exercise)).isEmpty()
    }
}
