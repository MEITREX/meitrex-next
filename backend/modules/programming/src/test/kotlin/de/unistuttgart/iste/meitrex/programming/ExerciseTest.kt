package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.programming.exercise.isWithin
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.BuildState
import de.unistuttgart.iste.meitrex.generated.dto.BuildStatus
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.programming.exercise.ExerciseService
import de.unistuttgart.iste.meitrex.programming.exercise.LanguageTemplates
import de.unistuttgart.iste.meitrex.programming.exercise.TemplateTree
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class ExerciseTest(
    @Autowired private val service: ExerciseService,
    @Autowired private val templates: LanguageTemplates,
    @Autowired private val grading: GradingService,
) : ProgrammingTest() {
    private fun GraphQlTester.Response.fails(message: String) {
        errors().satisfy { errors -> assertThat(errors.map { it.message }.toString()).contains(message) }
    }

    @Test
    fun `creating an exercise creates everything that belongs to it`() {
        val exercise = createExercise()
        verify { assignments.createCodeAssignment(course, exercise, 8.0, null) }
        exercise(exercise, "shortName totalCredits ready setup { buildImage repositories { kind cloneUrl } solutionBuild { build { state queuePosition } } templateBuild { build { queuePosition } } }", admin)
            .path("$EXERCISE.setup.repositories[*].kind").entityList(String::class.java).containsExactly("TEMPLATE", "SOLUTION", "TESTS")
            .path("$EXERCISE.setup.repositories[2].cloneUrl").entity(String::class.java).satisfies { assertThat(it).matches("https://learn.example.org/git/[a-z0-9]{10}/search-tests\\.git") }
            .path("$EXERCISE.setup.solutionBuild.build.queuePosition").entity(Int::class.java).isEqualTo(1)
            .path("$EXERCISE.setup.templateBuild.build.queuePosition").entity(Int::class.java).isEqualTo(2)
            .path("$EXERCISE.ready").entity(Boolean::class.java).isEqualTo(false)
        assertThat(events.of<AssessmentContentMutatedEvent>().single().taskInformationList.single().publicText).isEqualTo("Find it.")
    }

    @Test
    fun `every built-in language has all its files`() {
        assertThat(templates.offered().map { it.id }).containsExactlyInAnyOrder("java-gradle", "java-maven", "python-pytest", "generic")
        for (template in templates.offered()) TemplateTree.entries.forEach { assertThat(templates.files(template.id, it)).describedAs("${template.id} $it").isNotEmpty() }
        assertThat(templates.files("java-gradle", TemplateTree.TEMPLATE).keys)
            .contains(".gitignore", ".vscode/eduide.json", "src/exercise/BinarySearch.java").noneMatch { it.contains("dot_") }
    }

    @Test
    fun `only course administrators change exercises`() {
        val exercise = readyExercise()
        for (user in listOf(student, tutor, stranger)) {
            update(exercise, "problemStatement: \"x\"", user).fails("no access to course")
            api.asUser(user).document("""mutation { updateProgrammingTestCases(assessmentId: "$exercise", input: []) { id } }""").execute().fails("no access to course")
            api.asUser(user).document("""mutation { rebuildProgrammingExercise(assessmentId: "$exercise") }""").execute().fails("no access to course")
        }
        exercise(exercise, "shortName", stranger).path(EXERCISE).valueIsNull()
        exercise(exercise, "shortName setup { buildImage }", student).path("$EXERCISE.setup").valueIsNull()
        exercise(exercise, "setup { buildImage testCases { name } }", tutor).path("$EXERCISE.setup.testCases[*].name").entityList(String::class.java).contains("a", "b", "c", "d")
    }

    @Test
    fun `build settings are checked`() {
        val exercise = readyExercise()
        update(exercise, "timeoutSeconds: 100000").fails("time limit")
        update(exercise, "memoryMb: 1000000").fails("memory limit")
        update(exercise, "network: EGRESS").fails("may not use the internet")
        update(exercise, """assignmentPaths: ["../tests"]""").fails("directories")
        update(exercise, """assignmentPaths: ["src/../../x"]""").fails("directories")
        update(exercise, """buildImage: "--privileged" """).fails("name of an image")
        update(exercise, """buildPhases: [{ name: "test", script: "x", resultPaths: ["/etc/*"] }]""").fails("relative")
        update(exercise, """buildPhases: [{ name: "test", script: "x", resultPaths: ["a/../../b.xml"] }]""").fails("relative")
        update(exercise, """buildPhases: [{ name: "test", script: "x", resultPaths: ["a' -o -name '*"] }]""").fails("relative")
        update(exercise, """buildPhases: [{ name: "test", script: "x" }]""").fails("where its test results are")
        update(exercise, "policy: LOCK").fails("needs a limit")
        update(exercise, "localClone: false, eduide: false").fails("need a way to work")
        assertThat(queue.claim("test")).describedAs("nothing was changed").isNull()

        update(exercise, "timeoutSeconds: 60").errors().verify()
        assertThat(queue.claim("test")!!.timeoutSeconds).describedAs("the solution is built with the new setting").isEqualTo(60)
    }

    @Test
    fun `null removes a date and a missing field keeps it`() {
        val due = OffsetDateTime.now().plusDays(1)
        val exercise = readyExercise(extra = """dueDate: "$due"""")
        update(exercise, "problemStatement: \"New\"").path("updateProgrammingExercise.dueDate").hasValue()
        update(exercise, "dueDate: null").path("updateProgrammingExercise.dueDate").valueIsNull()
        update(exercise, """releaseDate: "$due", dueDate: "${due.minusHours(1)}" """).fails("after the release date")
    }

    @Test
    fun `an allowed image does not allow others that begin the same`() {
        listOf("example.org/java", "example.org/java:25", "example.org/java@sha256:1", "example.org/java/gradle").forEach { assertThat(it.isWithin("example.org/java")).describedAs(it).isTrue() }
        listOf("example.org/java-evil", "example.org/jav", "example.org").forEach { assertThat(it.isWithin("example.org/java")).describedAs(it).isFalse() }
        assertThat("example.org/any".isWithin("example.org/")).isTrue()
    }

    @Test
    fun `starting is possible once the exercise is ready, released and unlocked`() {
        val unready = createExercise()
        tryToStart(unready).errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("NOT_READY") }
        finishBuild(passed = listOf("a"), failed = listOf("b"))
        tryToStart(unready).fails("being prepared")
        finishBuild() // template

        val future = OffsetDateTime.now().plusDays(1)
        val exercise = readyExercise(extra = """releaseDate: "$future"""")
        assertThat(events.of<AssessmentContentMutatedEvent>().map { it.assessmentId }).describedAs("search does not know it yet").doesNotContain(exercise)
        exercise(exercise, "problemStatement").path("$EXERCISE.problemStatement").entity(String::class.java).isEqualTo("")
        exercise(exercise, "problemStatement", tutor).path("$EXERCISE.problemStatement").entity(String::class.java).isEqualTo("Find it.")
        tryToStart(exercise).fails("not released")
        start(exercise, tutor)

        jdbc.sql("update programming.exercise set release_date = now()").update()
        service.publishReleasedStatements()
        service.publishReleasedStatements()
        assertThat(events.of<AssessmentContentMutatedEvent>().filter { it.assessmentId == exercise }).hasSize(1)
        every { contents.isAvailableToBeWorkedOn(exercise, student.id) } returns false
        exercise(exercise, "problemStatement").path("$EXERCISE.problemStatement").entity(String::class.java).isEqualTo("")
        tryToStart(exercise).errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("NOT_AVAILABLE") }
        every { contents.isAvailableToBeWorkedOn(exercise, student.id) } returns true
        val first = start(exercise)
        assertThat(start(exercise)).describedAs("starting twice gives the same repository").isEqualTo(first)
        tryToStart(exercise, stranger).fails("no access to course")
    }

    @Test
    fun `a new exercise is announced once, when students can start it`() {
        every { contents.contentsByIds(any()) } answers {
            firstArg<List<UUID>>().map { mockk<Content> { every { id } returns it; every { metadata.name } returns "Search" } }
        }
        fun announcements(exercise: UUID): List<NotificationEvent> {
            service.announceNew()
            return events.of<NotificationEvent>().filter { it.link == "/courses/$course/assignment/$exercise" }
        }
        val exercise = createExercise()
        finishBuild(passed = listOf("a"), failed = listOf("b"))
        finishBuild() // template
        assertThat(announcements(exercise)).describedAs("the solution does not pass yet").isEmpty()

        val solution = repository(exercise, ProgrammingRepositoryKind.SOLUTION)
        val git = Git.clone(url(solution, token(solution, admin)))
        fun buildSolution(content: String) {
            git.commit("src/a" to content)
            assertThat(git.push().exitCode).isZero()
            finishBuild(passed = listOf("a", "b"))
        }
        buildSolution("1")
        settings.set(ProgrammingSettings.ENABLED.key, false, course)
        assertThat(announcements(exercise)).describedAs("switched off in the course").isEmpty()
        settings.reset(ProgrammingSettings.ENABLED.key, course)
        val event = announcements(exercise).single()
        assertThat(event).usingRecursiveComparison().ignoringFields("timestamp", "eventId").isEqualTo(
            NotificationEvent(course, emptyList(), ServerSource.PROGRAMMING, "New programming exercise: Search", "/courses/$course/assignment/$exercise", ""),
        )
        buildSolution("2")
        assertThat(announcements(exercise)).describedAs("announced before").containsExactly(event)

        val later = readyExercise(extra = """releaseDate: "${OffsetDateTime.now().plusDays(1)}", dueDate: "${OffsetDateTime.now().plusDays(2)}"""")
        fun setDates(release: String, due: String) =
            jdbc.sql("update programming.exercise set release_date = now() + interval '$release', due_date = now() + interval '$due' where assessment_id = :id").param("id", later).update()
        assertThat(announcements(later)).describedAs("not released").isEmpty()
        setDates("-2 days", "-1 day")
        assertThat(announcements(later)).describedAs("over").isEmpty()
        setDates("-2 days", "1 day")
        assertThat(announcements(later)).hasSize(1)
        setDates("1 day", "2 days")
        assertThat(announcements(later)).hasSize(1)
        setDates("-1 day", "2 days")
        assertThat(announcements(later)).describedAs("a second release is not new").hasSize(1)
    }

    @Test
    fun `repositories of others look as if they did not exist`() {
        val exercise = readyExercise()
        val (participation, repository) = start(exercise)
        fun call(field: String, user: LoggedInUser) = api.asUser(user).document("mutation { $field }").execute()
        for (field in listOf("""gitCredential(repositoryId: "$repository") { token }""", """startIdeSession(repositoryId: "$repository") { url }""", """requestProgrammingBuild(repositoryId: "$repository") { id }""")) {
            call(field, otherStudent).fails("not found")
        }
        val tests = repository(exercise, ProgrammingRepositoryKind.TESTS)
        call("""gitCredential(repositoryId: "$tests") { token }""", student).fails("not found")
        val foreignSubscription = api.asUser(otherStudent).document("""subscription { programmingBuildStatus(participationId: "$participation") { state } }""")
        assertThatThrownBy { foreignSubscription.executeSubscription().toFlux().blockFirst(Duration.ofSeconds(5)) }.hasStackTraceContaining("not found")
        // a push without a build gets one, and asking again changes nothing
        pushUnrecorded(repository)
        val request = """requestProgrammingBuild(repositoryId: "$repository") { id }"""
        val submission = call(request, student).path("requestProgrammingBuild.id").entity(UUID::class.java).get()
        call(request, student).path("requestProgrammingBuild.id").entity(UUID::class.java).isEqualTo(submission)
        api.asUser(otherStudent).document("""{ programmingSubmission(id: "$submission") { id } }""").execute().path("programmingSubmission").valueIsNull()
        api.asUser(tutor).document("""{ programmingSubmission(id: "$submission") { id } }""").execute().path("programmingSubmission.id").hasValue()
    }

    @Test
    fun `the link to the browser IDE has the form that EduIDE expects`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        fun launch() = api.asUser(student).document("""mutation { startIdeSession(repositoryId: "$repository") { url } }""").execute()
        fun isAvailable() = exercise(exercise, "ideAvailable").path("$EXERCISE.ideAvailable").entity(Boolean::class.java).get()
        assertThat(isAvailable()).isTrue()
        val url = launch().path("startIdeSession.url").entity(String::class.java).get()
        assertThat(url).matches(
            "https://ide\\.example\\.org/\\?appDef=java-25-standalone&title=search&persistence=volume" +
                "#gitUri=https%3A%2F%2Fgit%3Amxg_[A-Za-z0-9_-]+%40learn\\.example\\.org%2Fgit%2F[a-z0-9]+%2Fsearch-[a-z0-9]{8}\\.git",
        )
        launch().path("startIdeSession.url").entity(String::class.java).isEqualTo(url)

        settings.set(ProgrammingSettings.IDE.key, false, course)
        assertThat(isAvailable()).isFalse()
        launch().errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("FEATURE_DISABLED") }
        settings.set(ProgrammingSettings.IDE.key, true, course)
        settings.set(ProgrammingSettings.IDE.key, false, null)
        assertThat(isAvailable()).describedAs("a course cannot switch on what the installation switched off").isFalse()
        settings.reset(ProgrammingSettings.IDE.key, course)
        settings.reset(ProgrammingSettings.IDE.key, null)
    }

    @Test
    fun `an exercise for the browser IDE alone gives students no token`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val early = token(repository)
        update(exercise, "localClone: false").errors().verify()
        api.asUser(student).document("""mutation { gitCredential(repositoryId: "$repository") { token } }""").execute().fails("browser IDE")
        assertThat(Git.tryClone(url(repository, early)).second.output).contains("browser IDE")
    }

    @Test
    fun `one participation is shown to its owner and to staff`() {
        val exercise = readyExercise(extra = """dueDate: "${OffsetDateTime.now().plusHours(1)}"""")
        configureTests(exercise, "b" to "weight: 1, visibility: AFTER_DUE_DATE", "c" to "weight: 1, visibility: NEVER")
        val (participation, repository) = start(exercise)
        start(exercise, otherStudent)
        val git = Git.clone(url(repository, token(repository)))
        val commits = List(2) { number -> git.commit("src/a" to "$number").also { git.push() } }
        finishBuild(passed = listOf("a", "b", "c", "d"))
        fun ask(user: LoggedInUser) = api.asUser(user).document(
            """{ programmingParticipation(id: "$participation") { userId canPush submissions { commitSha result { credits unreleasedTests log tests { testCase { name } } } } } }""",
        ).execute()
        val result = "programmingParticipation.submissions[0].result"
        ask(tutor).path("programmingParticipation.submissions[*].commitSha").entityList(String::class.java).containsExactly(*commits.reversed().toTypedArray())
            .path("$result.credits").entity(Double::class.java).isEqualTo(8.0)
            .path("$result.log").entity(String::class.java).satisfies { assertThat(it).contains("secret") }
        ask(student).path("programmingParticipation.userId").entity(UUID::class.java).isEqualTo(student.id)
            .path("$result.credits").entity(Double::class.java).satisfies { assertThat(it).isLessThan(8.0) }
            .path("$result.unreleasedTests").entity(Int::class.java).isEqualTo(1)
            .path("$result.log").valueIsNull()
            .path("$result.tests[*].testCase.name").entityList(String::class.java).containsExactly("a", "d")
        for (user in listOf(otherStudent, stranger, student.copy(courseMemberships = emptyList()))) ask(user).path("programmingParticipation").valueIsNull()
        api.asUser(tutor).document("""{ programmingParticipation(id: "${UUID.randomUUID()}") { id } }""").execute().path("programmingParticipation").valueIsNull()
    }

    @Test
    fun `staff see all builds of their exercise proceed`() {
        val exercise = readyExercise()
        val other = createExercise()
        repeat(2) { finishBuild(passed = listOf("a")) }
        val started = listOf(student, otherStudent).map { start(exercise, it).repository to it }
        val solution = repository(exercise, ProgrammingRepositoryKind.SOLUTION)
        fun subscribe(id: UUID, user: LoggedInUser) = api.asUser(user)
            .document("""subscription { programmingExerciseBuildStatus(assessmentId: "$id") { submissionId repositoryId state queuedAt error } }""").executeSubscription()

        for (user in listOf(student, stranger)) {
            assertThatThrownBy { subscribe(exercise, user).toFlux().blockFirst(Duration.ofSeconds(5)) }.hasStackTraceContaining("no access to course")
        }
        val seen = CopyOnWriteArrayList<BuildStatus>()
        val foreign = CopyOnWriteArrayList<BuildStatus>()
        val subscriptions = listOf(exercise to seen, other to foreign).map { (id, list) ->
            subscribe(id, tutor).toFlux("programmingExerciseBuildStatus", BuildStatus::class.java).subscribe { list += it }
        }
        fun sees(repository: UUID, state: BuildState) =
            await().atMost(Duration.ofSeconds(5)).until { seen.any { it.repositoryId == repository && it.state == state } }
        try {
            for ((repository, user) in started) {
                Git.clone(url(repository, token(repository, user))).apply { commit("src/a" to "1") }.push()
                sees(repository, BuildState.QUEUED)
                finishBuild(passed = listOf("a"))
                sees(repository, BuildState.SUCCEEDED)
            }
            val git = Git.clone(url(solution, token(solution, admin)))
            git.commit("src/a" to "1")
            assertThat(git.push().exitCode).isZero()
            sees(solution, BuildState.QUEUED)
            val job = queue.claim("test")!!
            sees(solution, BuildState.RUNNING)
            queue.fail(job.jobId, job.leaseToken, BuildProtocol.Failure("no such image", retryable = false))
            sees(solution, BuildState.ERROR)
            assertThat(seen.last { it.state == BuildState.ERROR }.error).isEqualTo("no such image")
            assertThat(foreign).isEmpty()
        } finally {
            subscriptions.forEach { it.dispose() }
        }
    }

    @Test
    fun `subscribers see a build proceed`() {
        val exercise = readyExercise()
        val (participation, repository) = start(exercise)
        val states = mutableListOf<BuildState>()
        val subscription = api.asUser(student).document("""subscription { programmingBuildStatus(participationId: "$participation") { submissionId repositoryId state queuedAt } }""")
            .executeSubscription().toFlux("programmingBuildStatus", BuildStatus::class.java).subscribe { synchronized(states) { states += it.state } }
        try {
            val git = Git.clone(url(repository, token(repository)))
            git.commit("src/a" to "1")
            git.push()
            await().atMost(Duration.ofSeconds(5)).until { synchronized(states) { BuildState.QUEUED in states } }
            finishBuild(passed = listOf("a"))
            await().atMost(Duration.ofSeconds(5)).until { synchronized(states) { BuildState.SUCCEEDED in states } }
        } finally {
            subscription.dispose()
        }
    }

    @Test
    fun `subscribers hear of the release of the results`() {
        val exercise = readyExercise("a", "h", extra = """dueDate: "${OffsetDateTime.now().plusHours(1)}"""", hidden = listOf("h"))
        val (participation, repository) = start(exercise)
        val git = Git.clone(url(repository, token(repository)))
        git.commit("src/a" to "1")
        assertThat(git.push().output).contains("/courses/$course/assignment/$exercise")
        finishBuild(passed = listOf("a"))
        jdbc.sql("update programming.exercise set due_date = now() - interval '1 minute'").update()
        grading.releaseDueResults()
        finishBuild(passed = listOf("a", "h"))
        val states = CopyOnWriteArrayList<BuildState>()
        val subscription = api.asUser(student).document("""subscription { programmingBuildStatus(participationId: "$participation") { submissionId repositoryId state queuedAt } }""")
            .executeSubscription().toFlux("programmingBuildStatus", BuildStatus::class.java).subscribe { states += it.state }
        try {
            // what the end of the build sends may still be on its way
            await().during(Duration.ofMillis(300)).atMost(Duration.ofSeconds(5)).until { true }
            states.clear()
            grading.releaseDueResults()
            await().atMost(Duration.ofSeconds(5)).until { BuildState.SUCCEEDED in states }
        } finally {
            subscription.dispose()
        }
    }
}
