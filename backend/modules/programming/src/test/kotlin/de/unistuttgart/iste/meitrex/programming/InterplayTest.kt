package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.programming.exercise.PushService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Cases where several users, courses or changes meet. */
class InterplayTest(
    @Autowired private val pushes: PushService,
    @Autowired private val transaction: TransactionTemplate,
) : ProgrammingTest() {
    private var version = 0

    private fun cloneOf(repository: UUID, user: LoggedInUser = student) = Git.clone(url(repository, token(repository, user)))

    private fun Git.submit(): String = commit("src/work.txt" to "version ${++version}").also { check(push().exitCode == 0) }

    private fun changeTests(exercise: UUID) = cloneOf(repository(exercise, ProgrammingRepositoryKind.TESTS), admin).submit()

    private fun progress() = events.of<ContentProgressedEvent>()

    private val counted = "$EXERCISE.myParticipation.counted.result"

    private fun result(exercise: UUID) =
        exercise(exercise, "myParticipation { counted { result { credits maxCredits unreleasedTests log } } submissions { build { state } } }")

    // --- who sees what ---

    @Test
    fun `staff of one course stay students in another, also when both are asked for at once`() {
        val exercise = readyExercise()
        cloneOf(start(exercise).repository).submit()
        finishBuild(passed = listOf("a"), failed = listOf("b", "c", "d"))

        val otherCourse = UUID.randomUUID()
        val both = student.copy(courseMemberships = student.courseMemberships + student.courseMemberships.single().copy(courseId = otherCourse, role = UserRoleInCourse.ADMINISTRATOR))
        every { courses.courseIdOfChapter(chapter) } returns otherCourse
        every { courses.membershipsOfUser(both.id, any()) } returns both.courseMemberships.map { CourseMembership(both.id, it.courseId, it.role, mockk()) }
        every { contents.createAssessment(otherCourse, any()) } answers {
            AssignmentAssessment(mockk(relaxed = true), UUID.randomUUID(), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), emptyList(), true, false)
        }
        every { assignments.createCodeAssignment(otherCourse, any(), any(), any()) } answers { assignment(secondArg(), otherCourse) }
        val own = createExercise(user = both)
        repeat(2) { finishBuild(passed = listOf("a")) }
        val repository = start(own, both).repository
        cloneOf(repository, both).submit()
        finishBuild(passed = listOf("a"))

        val answer = api.asUser(both).document(
            """{ findAssignmentsByAssessmentIds(assessmentIds: ["$own", "$exercise"]) { programmingExercise { setup { buildImage } myParticipation { counted { result { log } } } } } }""",
        ).execute()
        answer.path("findAssignmentsByAssessmentIds[0].programmingExercise.myParticipation.counted.result.log").hasValue()
            .path("findAssignmentsByAssessmentIds[1].programmingExercise.setup").valueIsNull()
            .path("findAssignmentsByAssessmentIds[1].programmingExercise.myParticipation.counted.result.log").valueIsNull()
    }

    @Test
    fun `students learn why there is no result, but not what the tests look like`() {
        val exercise = readyExercise()
        val git = cloneOf(start(exercise).repository)
        fun phase(name: String, exitCode: Int?, log: String) = BuildProtocol.PhaseResult(name, exitCode, 1, log)
        fun studentLog() = result(exercise).path("$counted.log").entity(String::class.java).get()

        git.submit()
        finishBuild(outcome = BuildProtocol.Outcome.BUILD_FAILED, phases = listOf(phase("compile", 0, ""), phase("compile-tests", 1, "Test.java:14: assertEquals(secret)")))
        assertThat(studentLog()).contains("don't compile against your code").doesNotContain("secret")

        git.submit()
        finishBuild(outcome = BuildProtocol.Outcome.BUILD_FAILED, phases = listOf(phase("compile", 0, ""), phase("compile-tests", 0, ""), phase("test", 1, "secret")), truncated = true)
        assertThat(studentLog()).contains("too large").doesNotContain("secret")

        git.submit()
        finishBuild(outcome = BuildProtocol.Outcome.BUILD_FAILED, phases = listOf(phase("compile", 0, ""), phase("compile-tests", 0, ""), phase("test", 137, "secret")))
        assertThat(studentLog()).contains("without results").doesNotContain("secret")
    }

    // --- dates ---

    @Test
    fun `an extension never shortens`() {
        val now = OffsetDateTime.now()
        val exercise = readyExercise(extra = """dueDate: "${now.plusDays(1)}"""")
        val participation = start(exercise).participation
        api.asUser(admin).document("""mutation { setProgrammingExtension(participationId: "$participation", dueDate: "${now.plusDays(2)}") { id } }""").executeAndVerify()
        fun mine() = exercise(exercise, "myParticipation { dueDate canPush }")
        fun due() = mine().path("$EXERCISE.myParticipation.dueDate").entity(OffsetDateTime::class.java).get().toLocalDate()
        fun isUtc(days: Long) = now.plusDays(days).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate()
        assertThat(due()).isEqualTo(isUtc(2))

        update(exercise, """dueDate: "${now.plusDays(10)}"""").errors().verify()
        assertThat(due()).isEqualTo(isUtc(10))
        jdbc.sql("update programming.participation set due_date_override = now() - interval '1 day'").update()
        mine().path("$EXERCISE.myParticipation.canPush").entity(Boolean::class.java).isEqualTo(true)
        update(exercise, "dueDate: null").errors().verify()
        mine().path("$EXERCISE.myParticipation.dueDate").valueIsNull().path("$EXERCISE.myParticipation.canPush").entity(Boolean::class.java).isEqualTo(true)
    }

    @Test
    fun `the same due date in another offset is no change`() {
        val due = OffsetDateTime.of(2031, 1, 10, 12, 0, 0, 0, ZoneOffset.ofHours(1))
        val exercise = readyExercise(extra = """dueDate: "$due"""")
        jdbc.sql("update programming.exercise set results_released_at = now()").update()
        update(exercise, """problemStatement: "x", dueDate: "$due"""").errors().verify()
        update(exercise, """dueDate: "${due.plusHours(1)}"""").errors().satisfy { assertThat(it.single().message).contains("cannot be changed") }
    }

    // --- hidden tests ---

    @Test
    fun `results stay closed while hidden tests are missing`() {
        val exercise = readyExercise(extra = """dueDate: "${OffsetDateTime.now().plusDays(1)}"""")
        configureTests(exercise, "c" to "weight: 1, visibility: AFTER_DUE_DATE", "d" to "weight: 1, visibility: AFTER_DUE_DATE")
        changeTests(exercise)
        repeat(2) { finishBuild(passed = listOf("a", "b")) }
        val git = cloneOf(start(exercise).repository)
        git.submit()
        finishBuild(passed = listOf("a", "b"))
        assertThat(progress()).describedAs("a success could not be taken back").isEmpty()
        update(exercise, "dueDate: null").errors().satisfy { assertThat(it.single().message).contains("needs a due date") }

        changeTests(exercise)
        repeat(2) { finishBuild(passed = listOf("a", "b", "c", "renamed")) }
        exercise(exercise, "setup { testCases { name visibility active } }", tutor)
            .path("$EXERCISE.setup.testCases[?(@.name == 'c')].visibility").entityList(String::class.java).containsExactly("AFTER_DUE_DATE")
            .path("$EXERCISE.setup.testCases[?(@.name == 'renamed')].visibility").entityList(String::class.java).containsExactly("AFTER_DUE_DATE")
            .path("$EXERCISE.setup.testCases[?(@.name == 'a')].visibility").entityList(String::class.java).containsExactly("ALWAYS")
        result(exercise).path("$counted.unreleasedTests").entity(Int::class.java).isEqualTo(2)
    }

    @Test
    fun `a changed list of tests reaches the gradings`() {
        val exercise = readyExercise()
        cloneOf(start(exercise).repository).submit()
        finishBuild(passed = listOf("a", "b"), failed = listOf("c", "d"))
        assertThat(gradings.last().achievedCredits).isEqualTo(4.0)
        changeTests(exercise)
        finishBuild(passed = listOf("a", "b"))
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(8.0)
        assertThat(gradings.last().achievedCredits).isEqualTo(8.0)
    }

    // --- builds ---

    @Test
    fun `a push leaves the rebuild of an older result alone`() {
        val exercise = readyExercise()
        update(exercise, "scoring: BEST").errors().verify()
        val git = cloneOf(start(exercise).repository)
        git.submit()
        finishBuild(passed = listOf("a", "b", "c", "d"))
        api.asUser(admin).document("""mutation { rebuildProgrammingExercise(assessmentId: "$exercise") }""").executeAndVerify()
        git.submit()
        result(exercise).path("$EXERCISE.myParticipation.submissions[*].build.state").entityList(String::class.java).containsExactly("QUEUED", "QUEUED")
        finishBuild(passed = listOf("a"))
        finishBuild(passed = listOf("a", "b"))
        result(exercise).path("$counted.credits").entity(Double::class.java).isEqualTo(4.0)
    }

    @Test
    fun `present limits hold for exercises that already exist`() {
        val exercise = readyExercise()
        val git = cloneOf(start(exercise).repository)
        val limits = mapOf(ProgrammingSettings.MAX_TIMEOUT.key to 20, ProgrammingSettings.MAX_MEMORY.key to 128, ProgrammingSettings.MAX_CPU.key to 500)
        try {
            limits.forEach { (key, value) -> settings.set(key, value, null) }
            git.submit()
            with(queue.claim("test")!!) { assertThat(listOf(timeoutSeconds, memoryMb, cpuMillis)).containsExactly(20, 128, 500) }
        } finally {
            limits.keys.forEach { settings.reset(it, null) }
        }
    }

    @Test
    fun `a build that needs the internet does not run without it, and staff learn why`() {
        val exercise = readyExercise()
        val git = cloneOf(start(exercise).repository)
        jdbc.sql("update programming.exercise set network = 'EGRESS'").update()
        git.commit("src/a" to "1")
        assertThat(git.push().output).contains("cannot be built")
        assertThat(queue.claim("test")).isNull()
        exercise(exercise, "myParticipation { submissionCount submissions { build { state error } } }")
            .path("$EXERCISE.myParticipation.submissions[0].build.state").entity(String::class.java).isEqualTo("ERROR")
            .path("$EXERCISE.myParticipation.submissions[0].build.error").valueIsNull()
            .path("$EXERCISE.myParticipation.submissionCount").entity(Int::class.java).isEqualTo(0)
        exercise(exercise, "setup { participations { submissions { build { error } } } }", tutor)
            .path("$EXERCISE.setup.participations[0].submissions[0].build.error").entity(String::class.java).satisfies { assertThat(it).contains("internet") }
    }

    // --- pushes that could not be recorded ---

    @Test
    fun `a push that was not recorded is caught up on, whatever happened since`() {
        val exercise = readyExercise()
        val git = cloneOf(start(exercise).repository)
        git.commit("src/a" to "1")
        jdbc.sql("alter table programming.submission add constraint broken check (false) not valid").update()
        try {
            assertThat(git.push().output).contains("tried again")
        } finally {
            jdbc.sql("alter table programming.submission drop constraint broken").update()
        }
        git.submit()
        assertThatCode { repeat(2) { pushes.recordMissed() } }.doesNotThrowAnyException()
        result(exercise).path("$EXERCISE.myParticipation.submissions[*].build.state").entityList(String::class.java).containsExactly("QUEUED")
    }

    @Test
    fun `the date that a commit claims does no harm`() {
        val exercise = readyExercise()
        val git = cloneOf(start(exercise).repository)
        for (date in listOf("9223372036854775807", "9223372036854775", "99999999999999")) {
            git.directory.resolve("c").toFile().writeText(
                "tree ${git.ok("rev-parse", "HEAD^{tree}")}\nparent ${git.ok("rev-parse", "HEAD")}\nauthor A <a@b.c> 1700000000 +0000\ncommitter A <a@b.c> $date +0000\n\nx\n",
            )
            val commit = git.ok("hash-object", "-t", "commit", "--literally", "-w", "c")
            assertThat(git.push("origin", "$commit:refs/heads/main").output).contains("queued for building")
            git.ok("reset", "--hard", commit)
        }
    }

    // --- changes at the same time ---

    @Test
    fun `changes at the same time do not undo each other`() {
        val exercise = readyExercise(extra = """dueDate: "${OffsetDateTime.now().plusDays(1)}"""")
        val participation = start(exercise).participation
        fun extend() = api.asUser(admin)
            .document("""mutation { setProgrammingExtension(participationId: "$participation", dueDate: "${OffsetDateTime.now().plusDays(2)}") { id } }""").execute()

        transaction.executeWithoutResult {
            val loaded = participations.findById(participation).get()
            CompletableFuture.runAsync { extend().errors().verify() }.get(10, TimeUnit.SECONDS)
            loaded.reportedCredits = 3.0
        }
        assertThat(participations.findById(participation).get().dueDateOverride).describedAs("the extension survives a regrade").isNotNull()

        val late = transaction.execute {
            // as the release of the hidden results does it
            jdbc.sql("select assessment_id from programming.exercise for no key update").query(UUID::class.java).list()
            val late = CompletableFuture.supplyAsync(::extend)
            Thread.sleep(700)
            assertThat(late).describedAs("waits for the release").isNotDone()
            jdbc.sql("update programming.exercise set results_released_at = now()").update()
            late
        }!!
        late.get(10, TimeUnit.SECONDS).errors().satisfy { assertThat(it.single().message).contains("already shown") }
    }
}
