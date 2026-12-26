package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.contracts.programming.ProgrammingApi
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.programming.build.LeaseLostException
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.data.Offset.offset
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import java.io.ByteArrayInputStream
import java.time.OffsetDateTime
import java.util.UUID
import java.util.zip.ZipInputStream

class GradingTest(@Autowired private val grading: GradingService, @Autowired private val programming: ProgrammingApi) : ProgrammingTest() {
    private var pushes = 0

    private fun Git.submit(): String = commit("src/work.txt" to "version ${++pushes}").also { check(push().exitCode == 0) }

    private fun cloneOf(started: Started) = Git.clone(url(started.repository, token(started.repository)))

    private fun result(exercise: UUID, user: LoggedInUser = student) = exercise(
        exercise,
        """hiddenTestCount myParticipation { submissionCount submissions { build { state } }
           counted { commitSha result { credits maxCredits penalty buildFailed unreleasedTests log tests { outcome message testCase { name } } } } }""",
        user,
    )

    private val counted = "$EXERCISE.myParticipation.counted.result"

    /** What students hear about their points. */
    private fun grades() = events.of<NotificationEvent>().filter { it.serverSource == ServerSource.GRADE }.toList()

    private fun progress() = events.of<ContentProgressedEvent>()

    @Test
    fun `credits follow the weights, and what changed is reported once`() {
        val exercise = readyExercise()
        configureTests(
            exercise,
            "a" to """weight: 3, visibility: ALWAYS, itemId: "${items[0]}"""",
            "b" to """weight: 1, visibility: ALWAYS, itemId: "${items[0]}"""",
            "c" to """weight: 4, visibility: ALWAYS, itemId: "${items[1]}"""",
            "d" to "weight: 5, visibility: NEVER",
        )
        val git = cloneOf(start(exercise))
        val commit = git.submit()
        finishBuild(passed = listOf("a", "c"), failed = listOf("b", "d"))

        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(7.0)
            .path("$counted.maxCredits").entity(Double::class.java).isEqualTo(8.0)
            .path("$counted.tests[*].testCase.name").entityList(String::class.java).containsExactly("a", "b", "c")
            .path("$counted.tests[1].message").entity(String::class.java).isEqualTo("b is wrong")
            .path("$counted.log").valueIsNull()
        assertThat(gradings.last().achievedCredits).isEqualTo(7.0)
        with(progress().single()) {
            assertThat(userId).isEqualTo(student.id)
            assertThat(success).isTrue()
            assertThat(correctness).isEqualTo(7.0 / 8)
            assertThat(responses).containsExactlyInAnyOrder(ContentProgressedEvent.Response(items[0], 0.75f), ContentProgressedEvent.Response(items[1], 1f))
        }

        git.submit()
        finishBuild(passed = listOf("a", "c"), failed = listOf("b", "d"))
        assertThat(progress()).describedAs("same credits, no second report").hasSize(1)
        assertThat(grades()).describedAs("they see the result of a push at once").isEmpty()
        configureTests(exercise, "a" to "weight: 1, visibility: ALWAYS")
        assertThat(progress()).describedAs("regraded").hasSize(2)
        with(grades().single()) {
            assertThat(title).isEqualTo("Points changed: Search")
            assertThat(userIds).containsExactly(student.id)
            assertThat(link).isEqualTo("/courses/$course/assignment/$exercise#results")
        }
        assertThat(programming.visibleResult(student.id, exercise)!!.commitSha).isNotEqualTo(commit)
    }

    @Test
    fun `other total credits change stored results without a build`() {
        val exercise = readyExercise()
        val git = cloneOf(start(exercise))
        git.submit()
        finishBuild(passed = listOf("a", "b", "c"), failed = listOf("d"))
        assertThat(gradings.last().achievedCredits).isEqualTo(6.0)

        update(exercise, "totalCredits: 20").errors().verify()
        verify { assignments.changeCodeCredits(exercise, 20.0) }
        assertThat(jdbc.sql("select count(*) from programming.build_job where state in ('QUEUED', 'RUNNING')").query(Int::class.java).single()).isZero()
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(15.0)
            .path("$counted.maxCredits").entity(Double::class.java).isEqualTo(20.0)
        assertThat(gradings.last().achievedCredits).isEqualTo(15.0)
        assertThat(progress()).describedAs("the same share is no new progress").hasSize(1)

        update(exercise, "policy: PENALTY, policyLimit: 1, policyPenalty: 5").errors().verify()
        git.submit()
        finishBuild(passed = listOf("a", "b", "c"), failed = listOf("d"))
        assertThat(gradings.last().achievedCredits).isEqualTo(10.0)
        assertThat(progress().last().success).describedAs("half of 20 is enough").isTrue()
        val before = progress().size
        update(exercise, "totalCredits: 10").errors().verify()
        assertThat(gradings.last().achievedCredits).describedAs("the penalty keeps its size").isEqualTo(2.5)
        assertThat(progress()).hasSize(before + 1)
        assertThat(progress().last().correctness).isEqualTo(0.25)
        assertThat(progress().last().success).isFalse()

        for (wrong in listOf("0", "-1")) update(exercise, "totalCredits: $wrong").errors().satisfy { assertThat(it).isNotEmpty() }
        exercise(exercise, "totalCredits").path("$EXERCISE.totalCredits").entity(Double::class.java).isEqualTo(10.0)
    }

    @Test
    fun `tests that are missing, skipped or reported twice do not pass, and new ones are ignored`() {
        val exercise = readyExercise()
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a", "b", "b", "invented"))
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(2.0)
            .path("$counted.tests[*].outcome").entityList(String::class.java).containsExactly("PASSED", "DUPLICATE", "NOT_RUN", "NOT_RUN")
    }

    @Test
    fun `hidden tests stay hidden until the due date has passed for everyone`() {
        val exercise = readyExercise(extra = """dueDate: "${OffsetDateTime.now().plusHours(1)}"""")
        configureTests(
            exercise, "c" to "weight: 1, visibility: AFTER_DUE_DATE", "d" to "weight: 1, visibility: AFTER_DUE_DATE", "a" to "weight: 1, visibility: NEVER",
        )
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("b", "c"), failed = listOf("a", "d"))

        result(exercise).path("$counted.tests[*].testCase.name").entityList(String::class.java).containsExactly("b")
            .path("$counted.unreleasedTests").entity(Int::class.java).isEqualTo(2)
            .path("$EXERCISE.hiddenTestCount").entity(Int::class.java).isEqualTo(2)
            .path("$counted.credits").entity(Double::class.java).satisfies { assertThat(it).isCloseTo(8.0 / 3, offset(1e-9)) }
            .path("$counted.maxCredits").entity(Double::class.java).satisfies { assertThat(it).isCloseTo(8.0 / 3, offset(1e-9)) }
            .path("$counted.log").valueIsNull()
        with(programming.visibleResult(student.id, exercise)!!) {
            assertThat(tests.map { it.name }).containsExactly("b")
            assertThat(buildLog).isNull()
        }
        assertThat(gradings.last().achievedCredits).describedAs("students can read their grading").isCloseTo(8.0 / 3, offset(1e-9))
        assertThat(progress()).describedAs("a success could not be taken back").isEmpty()
        val staffResult = "$EXERCISE.setup.participations[0].counted.result"
        exercise(exercise, "setup { participations { counted { result { credits log tests { testCase { name } } } } } }", tutor)
            .path("$staffResult.tests[*].testCase.name").entityList(String::class.java).containsExactly("a", "b", "c", "d")
            .path("$staffResult.log").entity(String::class.java).satisfies { assertThat(it).contains("secret assertion") }

        jdbc.sql("update programming.exercise set due_date = now() - interval '1 minute'").update()
        jdbc.sql("update programming.participation set due_date_override = now() + interval '1 hour'").update()
        grading.releaseDueResults()
        assertThat(progress()).describedAs("somebody still has time").isEmpty()
        assertThat(grades()).isEmpty()
        jdbc.sql("update programming.participation set due_date_override = null").update()
        grading.releaseDueResults()
        grading.releaseDueResults()
        assertThat(progress().single().correctness).isCloseTo(2.0 / 3, offset(1e-9))
        assertThat(grades().map { it.title to it.userIds }).containsExactly("Final result: Search" to listOf(student.id))
        assertThat(gradings.last().achievedCredits).isCloseTo(16.0 / 3, offset(1e-9))
        result(exercise).path("$counted.tests[*].testCase.name").entityList(String::class.java).containsExactly("b", "c", "d")
            .path("$counted.maxCredits").entity(Double::class.java).isEqualTo(8.0)
    }

    @Test
    fun `a failed build shows students the compiler and counts nothing`() {
        val exercise = readyExercise()
        cloneOf(start(exercise)).submit()
        finishBuild(outcome = BuildProtocol.Outcome.BUILD_FAILED, phases = listOf(BuildProtocol.PhaseResult("compile", 1, 1, "missing semicolon")))
        result(exercise).path("$counted.buildFailed").entity(Boolean::class.java).isEqualTo(true)
            .path("$counted.credits").entity(Double::class.java).isEqualTo(0.0)
            .path("$counted.log").entity(String::class.java).satisfies { assertThat(it).contains("missing semicolon") }
        assertThat(progress().single().success).isFalse()
        assertThat(programming.visibleResult(student.id, exercise)!!.buildLog).contains("missing semicolon")
    }

    @Test
    fun `scoring and penalty decide which submission counts`() {
        val exercise = readyExercise()
        update(exercise, "policy: PENALTY, policyLimit: 1, policyPenalty: 1.5").errors().verify()
        val git = cloneOf(start(exercise))
        git.submit()
        finishBuild(passed = listOf("a", "b", "c"))
        git.submit()
        finishBuild(passed = listOf("a", "b", "c", "d"))
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(6.5).path("$counted.penalty").entity(Double::class.java).isEqualTo(1.5)
        git.submit()
        finishBuild(passed = listOf("a"))
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(0.0)
        update(exercise, "scoring: BEST").errors().verify()
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(6.5)
        assertThat(gradings.last().achievedCredits).isEqualTo(6.5)
    }

    @Test
    fun `a newer push overtakes a waiting build and frees its place in the policy`() {
        val exercise = readyExercise()
        update(exercise, "policy: LOCK, policyLimit: 2").errors().verify()
        val git = cloneOf(start(exercise))
        repeat(3) { git.submit() }
        result(exercise).path("$EXERCISE.myParticipation.submissions[*].build.state").entityList(String::class.java).containsExactly("QUEUED", "SUPERSEDED", "SUPERSEDED")
            .path("$EXERCISE.myParticipation.submissionCount").entity(Int::class.java).isEqualTo(1)
    }

    @Test
    fun `infrastructure failures are repeated, never graded, and can be asked for again`() {
        val exercise = readyExercise()
        val started = start(exercise)
        cloneOf(started).submit()
        val emptyResult = BuildProtocol.Result(BuildProtocol.Outcome.SUCCEEDED, emptyList(), emptyList(), truncated = false)
        repeat(3) { attempt ->
            val job = queue.claim("test")!!
            if (attempt == 1) { // an agent that fell silent and comes back
                jdbc.sql("update programming.build_job set lease_until = now() - interval '1 second' where id = :id").param("id", job.jobId).update()
                queue.recoverExpired()
                assertThatThrownBy { queue.finish(job.jobId, job.leaseToken, emptyResult) }.isInstanceOf(LeaseLostException::class.java)
                assertThat(queue.heartbeat(job.jobId, job.leaseToken, null).cancel).isTrue()
            } else {
                queue.fail(job.jobId, job.leaseToken, BuildProtocol.Failure("no space", retryable = true))
            }
        }
        assertThat(queue.claim("test")).isNull()
        result(exercise).path("$EXERCISE.myParticipation.submissions[0].build.state").entity(String::class.java).isEqualTo("ERROR")
            .path("$EXERCISE.myParticipation.submissionCount").entity(Int::class.java).isEqualTo(0)
            .path("$EXERCISE.myParticipation.counted").valueIsNull()
        assertThat(progress()).isEmpty()
        api.asUser(student).document("""mutation { requestProgrammingBuild(repositoryId: "${started.repository}") { build { state } } }""").execute()
            .path("requestProgrammingBuild.build.state").entity(String::class.java).isEqualTo("QUEUED")
    }

    @Test
    fun `changed tests build the solution again, students only on demand`() {
        val exercise = readyExercise()
        cloneOf(start(exercise)).submit()
        finishBuild(passed = listOf("a", "b", "c", "d"))
        val testsRepository = repository(exercise, ProgrammingRepositoryKind.TESTS)
        val tests = Git.clone(url(testsRepository, token(testsRepository, admin)))
        tests.commit("test/more.txt" to "x")
        assertThat(tests.push().exitCode).isZero()
        finishBuild(passed = listOf("a", "b", "e"))
        finishBuild()
        assertThat(queue.claim("test")).isNull()
        exercise(exercise, "setup { testCases { name active } }", tutor)
            .path("$EXERCISE.setup.testCases[?(@.active == true)].name").entityList(String::class.java).containsExactly("a", "b", "e")
        api.asUser(admin).document("""mutation { rebuildProgrammingExercise(assessmentId: "$exercise") }""").execute()
            .path("rebuildProgrammingExercise").entity(Int::class.java).isEqualTo(1)
        finishBuild(passed = listOf("a", "b", "e"))
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(8.0)
    }

    private fun finish(job: BuildProtocol.Job, passed: List<String> = emptyList(), failed: List<String> = emptyList()) = queue.finish(
        job.jobId, job.leaseToken,
        BuildProtocol.Result(
            BuildProtocol.Outcome.SUCCEEDED, emptyList(),
            passed.map { BuildProtocol.Test(it, BuildProtocol.TestOutcome.PASSED, null, 1) } + failed.map { BuildProtocol.Test(it, BuildProtocol.TestOutcome.FAILED, null, 1) },
            truncated = false,
        ),
    )

    private fun changeTests(exercise: UUID, content: String) {
        val tests = repository(exercise, ProgrammingRepositoryKind.TESTS)
        Git.clone(url(tests, token(tests, admin))).let { it.commit("test/more.txt" to content); check(it.push().exitCode == 0) }
    }

    @Test
    fun `a template that is built faster than the solution is built once more`() {
        val exercise = createExercise()
        val solution = queue.claim("test")!!
        finish(queue.claim("test")!!, failed = listOf("a", "b"))
        finish(solution, passed = listOf("a", "b"))
        val outcomes = { exercise(exercise, "setup { templateBuild { result { tests { outcome } } } }", tutor)
            .path("$EXERCISE.setup.templateBuild.result.tests[*].outcome").entityList(String::class.java).get() }
        assertThat(outcomes()).isEmpty()
        finish(queue.claim("test")!!, failed = listOf("a", "b"))
        assertThat(outcomes()).containsExactly("FAILED", "FAILED")
        assertThat(queue.claim("test")).describedAs("all is known now").isNull()

        update(exercise, "timeoutSeconds: 100").errors().verify()
        val again = queue.claim("test")!!
        finish(queue.claim("test")!!, failed = listOf("a", "b"))
        finish(again, passed = listOf("a", "b"))
        assertThat(queue.claim("test")).describedAs("the same tests as before").isNull()
    }

    @Test
    fun `a hand-in that is built while the tests change is built with the new ones`() {
        val exercise = readyExercise("a")
        val git = cloneOf(start(exercise))
        val credits = { result(exercise).path("$counted.credits").entity(Double::class.java).get() }

        // it started with the old tests, and ends after the solution showed a new one
        git.submit()
        val old = queue.claim("test")!!
        changeTests(exercise, "1")
        finishBuild(passed = listOf("a", "b"))
        finishBuild(failed = listOf("a", "b"))
        finish(old, passed = listOf("a"))
        finishBuild(passed = listOf("a", "b"))
        assertThat(credits()).isEqualTo(8.0)
        assertThat(queue.claim("test")).isNull()

        // it has the new tests already, and ends before the solution
        changeTests(exercise, "2")
        val solution = queue.claim("test")!!
        finishBuild(failed = listOf("a", "b", "c"))
        git.submit()
        finishBuild(passed = listOf("a", "b", "c"))
        finish(solution, passed = listOf("a", "b", "c"))
        finishBuild(failed = listOf("a", "b", "c")) // template
        finishBuild(passed = listOf("a", "b", "c"))
        assertThat(credits()).isEqualTo(8.0)
        result(exercise).path("$counted.tests[*].outcome").entityList(String::class.java).containsExactly("PASSED", "PASSED", "PASSED")
            .path("$EXERCISE.myParticipation.submissionCount").entity(Int::class.java).isEqualTo(2)
        assertThat(queue.claim("test")).isNull()
    }

    @Test
    fun `agents need the secret and the lease, and get no more than the build needs`() {
        val exercise = readyExercise()
        val git = cloneOf(start(exercise))
        git.commit(
            "src/Mine.java" to "mine", "build.gradle" to "hacked", "test/grading/BinarySearchTest.java" to "hacked", "junit-platform.properties" to "hacked",
        )
        check(git.push().exitCode == 0)

        fun client(secret: String?) = RestClient.builder().baseUrl("http://localhost:$port${BuildProtocol.PATH}")
            .defaultStatusHandler(HttpStatusCode::isError) { _, _ -> }
            .apply { client -> secret?.let { client.defaultHeader("Authorization", "Bearer $it") } }.build()

        fun RestClient.claim() = post().uri("/claim").contentType(MediaType.APPLICATION_JSON).body(BuildProtocol.ClaimRequest("x")).retrieve()
        for (secret in listOf(null, "wrong", "")) assertThat(client(secret).claim().toBodilessEntity().statusCode.value()).isEqualTo(401)
        val agent = client(AGENT_SECRET)
        val job = agent.claim().body(BuildProtocol.Job::class.java)!!
        assertThat(agent.claim().toBodilessEntity().statusCode.value()).isEqualTo(204)

        fun input(lease: String) = agent.get().uri("/jobs/{id}/input", job.jobId).header(BuildProtocol.LEASE_HEADER, lease).retrieve().toEntity(ByteArray::class.java)
        assertThat(input("wrong").statusCode.value()).isEqualTo(409)
        val files = ZipInputStream(ByteArrayInputStream(input(job.leaseToken).body!!)).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
        }
        assertThat(files.keys.filter { it.startsWith("assignment/") }).containsExactlyInAnyOrder("assignment/src/Mine.java", "assignment/src/exercise/BinarySearch.java")
        assertThat(files.getValue("build.gradle")).doesNotContain("hacked").contains("junit")
        assertThat(files.getValue("test/grading/BinarySearchTest.java")).doesNotContain("hacked")

        val result = BuildProtocol.Result(
            BuildProtocol.Outcome.SUCCEEDED, emptyList(), listOf(BuildProtocol.Test("a", BuildProtocol.TestOutcome.PASSED, null, null)), truncated = false,
        )
        fun finish(lease: String) = agent.post().uri("/jobs/{id}/result", job.jobId).header(BuildProtocol.LEASE_HEADER, lease)
            .contentType(MediaType.APPLICATION_JSON).body(result).retrieve().toBodilessEntity().statusCode.value()
        assertThat(finish("wrong")).isEqualTo(409)
        assertThat(finish(job.leaseToken)).isEqualTo(204)
        assertThat(finish(job.leaseToken)).describedAs("a result counts once").isEqualTo(409)
    }

    @Test
    fun `staff who try the exercise hear nothing of the points they change`() {
        val exercise = readyExercise()
        for (user in listOf(tutor, student)) {
            val started = start(exercise, user)
            Git.clone(url(started.repository, token(started.repository, user))).submit()
            finishBuild(passed = listOf("a", "b"), failed = listOf("c", "d"))
        }
        update(exercise, "totalCredits: 20").errors().verify()
        assertThat(grades().map { it.userIds }).containsExactly(listOf(student.id))
    }
}
