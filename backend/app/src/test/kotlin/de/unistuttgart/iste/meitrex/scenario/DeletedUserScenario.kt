package de.unistuttgart.iste.meitrex.scenario

import com.sun.net.httpserver.HttpServer
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.course.service.FormerMembers
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.programming.git.RepositoryRemoval
import de.unistuttgart.iste.meitrex.user.AccountJobs
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Searches the whole database and storage, so nothing here has to be changed for a new table, except that the student
 * must also do what fills it: see [NOT_TRIED].
 */
class DeletedUserScenario {
    private val repositories = Files.createTempDirectory("meitrex-git")

    @Test
    fun `of a deleted user nothing is left, and others keep everything`() = Model().use { model ->
        Meitrex(
            "deleted_user",
            "meitrex.ai.enabled" to true,
            "meitrex.ai.base-url" to model.url,
            "meitrex.ai.models.chat" to "chat",
            "meitrex.ai.background" to true,
            "meitrex.programming.enabled" to true,
            "meitrex.programming.repositories-path" to repositories,
            "meitrex.programming.token-key" to Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() }),
            "meitrex.programming.agent-secret" to "secret",
            "meitrex.keycloak.delete-accounts" to true,
            "meitrex.media.upload-check-interval" to "1s",
        ).use(::deleteUser)
    }

    private fun deleteUser(app: Meitrex) {
        val admin = app.signIn("admin", "super-user")
        val lecturer = app.signIn("lecturer", "course-creator")
        val leaving = app.signIn("leaving", "course-creator") // who may have media records
        val staying = app.signIn("staying", "course-creator")
        for ((key, value) in listOf("media.forum.anonymous-posts" to true, "gamification.items.startingCoins" to 50_000)) {
            admin.run("mutation(\$key: String!, \$value: JSON!) { updateSetting(key: \$key, value: \$value) { value } }", "key" to key, "value" to value)
        }
        val left = app.prepareCourse(lecturer, "Left course")
        val other = app.prepareCourse(lecturer, "Other course")
        listOf(staying, leaving).forEach { it.play() }
        val inLeft = listOf(staying, leaving).associateWith { it.takePart(app, left) }
        val inOther = listOf(staying, leaving).associateWith { it.takePart(app, other) }
        app.awaitTutor()
        listOf(staying, leaving).forEach { // outside of a course, which needs membership of any
            it.run("mutation(\$question: String!) { startTutorTurn(input: {question: \$question}) { id } }", "question" to "Outside of any course: who am I, ${it.person.firstName}?")
        }
        app.awaitTutor()
        app.settle()
        await().atMost(Duration.ofSeconds(60)).until { app.jdbc.queryForList("select from ai.job where state in ('QUEUED', 'RUNNING')").isEmpty() }

        val person = leaving.person
        val names = listOf(person.id.toString(), person.userName, person.email, person.firstName, person.lastName, leaving.nickname)
        val rows = app.rowsWith(names)
        assertThat(app.tablesOfUsers() - rows.keys - NOT_TRIED).describedAs("tables of users in which the scenario leaves nothing").isEmpty()
        assertThat(objectsWith(names)).isNotEmpty()
        val ofStaying = app.rowsWith(listOf(staying.id.toString()))

        // the user leaves one course, and the time to come back is over at once
        val problems = mutableListOf<String>()
        lecturer.run("""mutation { updateSetting(courseId: "${left.id}", key: "course.former-members.keep-days", value: 0) { value } }""")
        leaving.run("""mutation { leaveCourse(courseId: "${left.id}") { role } }""")
        app.settle()
        app.bean<FormerMembers>().deleteDue()
        val idsInLeft = left.ids + inLeft.getValue(leaving)
        val idsInOther = other.ids + inOther.getValue(leaving)
        problems += app.left("the course") {
            app.rowsWith(names).containing(idsInLeft).describe() + filesWith(inLeft.getValue(leaving).map { it.toString() })
        }
        problems += changes("other course", rows.containing(idsInOther), app.rowsWith(names).containing(idsInOther))
        problems += changes("other student", ofStaying, app.rowsWith(listOf(staying.id.toString())))

        // the whole user; for a day a mark refuses tokens that are still valid
        val deletion = admin.run("""mutation { deleteUser(userId: "${person.id}") { accountDeleted } }""")
        assertThat(deletion.at("/deleteUser/accountDeleted").asBoolean()).isTrue()
        assertThat(SignIn.exists(person)).isFalse()
        assertThat(leaving.post("{ currentUserInfo { id } }", emptyMap(), SignIn.token(person)).body()).doesNotContain(person.id.toString())
        val files = names + (inLeft + inOther).getValue(leaving).map { it.toString() }
        problems += app.left("the user") { (app.rowsWith(names) - ACCOUNTS).describe() + filesWith(files) }

        // an event that was on its way brings something back, but not for long
        val late = ContentProgressedEvent(person.id, other.quiz, success = true, correctness = 1.0, contentType = ContentProgressedEvent.ContentType.QUIZ)
        app.bean<DomainEvents>().publish(late)
        app.settle()
        assertThat(app.rowsWith(names)).hasSizeGreaterThan(1)
        app.jdbc.update("update $ACCOUNTS set deleted_at = deleted_at - interval '1 day' where deleted_at is not null")
        app.bean<AccountJobs>().finishDeletions()
        problems += app.left("the user a day later") { app.rowsWith(names).describe() + filesWith(files) }
        problems += changes("other student", ofStaying, app.rowsWith(listOf(staying.id.toString())))
        assertThat(problems.joinToString("\n")).isEmpty()

        // the discussion goes on without the name
        val thread = staying.run("""{ thread(id: "${inOther.getValue(leaving).first()}") { creatorId posts { content authorId } } }""")["thread"]
        assertThat(thread.uuid("/creatorId")).isEqualTo(DELETED_USER)
        assertThat(thread.list("/posts").map { it.uuid("/authorId") }).contains(DELETED_USER)
    }

    private class Course(
        val id: UUID, val chapter: UUID, val record: UUID, val media: UUID, val quiz: UUID, val drawnQuiz: UUID, val cards: UUID,
        val submission: UUID, val task: UUID, val uml: UUID, val sheet: UUID, val programming: UUID, val forum: UUID, val thread: UUID,
        val skills: List<UUID>, val lecturer: Client,
    ) {
        val ids = skills + listOf(id, chapter, record, media, quiz, drawnQuiz, cards, submission, task, uml, sheet, programming, forum, thread)
    }

    private fun Meitrex.prepareCourse(lecturer: Client, title: String): Course {
        val course = lecturer.createCourse(title)
        val chapter = lecturer.createChapter(course, 1)
        // no pause between two attempts at a diagram
        fun inputOf(name: String, type: String) = assessment(chapter, name, type) + ("assessmentMetadata" to mapOf("skillPoints" to 5, "skillTypes" to listOf("CREATE"), "initialLearningInterval" to 0))
        fun create(mutation: String, type: String): UUID =
            lecturer.run("mutation(\$assessment: CreateAssessmentInput!) { $mutation { id } }", "assessment" to inputOf("$title $type", type)).first().uuid("/id")

        val record = lecturer.uploadPdf("$title.pdf")
        val quiz = lecturer.createQuiz(chapter, "$title quiz", questions = 2)
        val drawnQuiz = lecturer.createQuiz(chapter, "$title drawn quiz", questions = 3)
        lecturer.run("""mutation { mutateQuiz(assessmentId: "$drawnQuiz") { setNumberOfRandomlySelectedQuestions(numberOfRandomlySelectedQuestions: 2) { assessmentId } } }""")
        lecturer.run("""mutation { mutateQuiz(assessmentId: "$drawnQuiz") { setQuestionPoolingMode(questionPoolingMode: RANDOM) { assessmentId } } }""")
        val submission = create("createSubmissionAssessment(assessmentInput: \$assessment, submissionExerciseInput: {endDate: \"${daysFromNow(7)}\"})", "SUBMISSION")
        val task = lecturer.run(
            """mutation { mutateSubmission(assessmentId: "$submission") { addTask(assessmentId: "$submission",
               submissionInput: {number: 1, name: "Task", maxScore: 10}, item: {associatedSkills: [], associatedBloomLevels: [APPLY]}) { modifiedTask { itemId } } } }""",
        ).uuid("/mutateSubmission/addTask/modifiedTask/itemId")
        val programming = create(
            "createProgrammingAssessment(assessmentInput: \$assessment, input: {shortName: \"sorting\", languageTemplate: \"java-gradle\", totalCredits: 10})", "ASSIGNMENT",
        )
        repeat(2) { BuildAgent(this, lecturer).build(programming, passed = 5) } // solution and template
        val media = lecturer.createMediaContent(chapter, "$title slides", listOf(record))
        lecturer.createStage(lecturer.createSection(chapter, "Section"), listOf(media))
        val forum = lecturer.run("""{ forumByCourseId(id: "$course") { id } }""").uuid("/forumByCourseId/id")
        return Course(
            course, chapter, record, media, quiz, drawnQuiz,
            lecturer.createFlashcards(chapter, "$title cards", cards = 2), submission, task,
            create("createUMLAssessment(assessmentInput: \$assessment, createUmlExerciseInput: {description: \"Draw\", totalPoints: 10, courseId: \"$course\"})", "UML_EXERCISE"),
            create("createAssignmentAssessment(assessmentInput: \$assessment, assignmentInput: {assignmentType: EXERCISE_SHEET, totalCredits: 10, exercises: [{itemId: \"${UUID.randomUUID()}\", totalExerciseCredits: 10, subexercises: []}]})", "ASSIGNMENT"),
            programming, forum,
            lecturer.run("""mutation { createInfoThread(thread: {forumId: "$forum", title: "Welcome", info: {content: "Ask here."}}) { id } }""").uuid("/createInfoThread/id"),
            lecturer.run("""{ coursesByIds(ids: ["$course"]) { skills { id } } }""").list("/coursesByIds/0/skills").map { it.uuid("/id") },
            lecturer,
        )
    }

    /** Everybody has one question at a time. */
    private fun Meitrex.awaitTutor() =
        await().atMost(Duration.ofSeconds(60)).until { jdbc.queryForList("select from ai.chat_turn where status = 'RUNNING'").isEmpty() }

    /** Everything a student can do in a course. Returns the ids of what this creates, first that of the question in the forum. */
    private fun Client.takePart(app: Meitrex, course: Course): List<UUID> {
        val lecturer = course.lecturer
        val name = "${person.firstName} ${person.lastName}"
        join(course.id)
        run("""mutation { loginUser(courseId: "${course.id}") }""")
        coursePage(course.id) // makes up the quests of the day
        run("""{ coursesByIds(ids: ["${course.id}"]) { widgetRecommendations { category } } tutorImmersiveWidgetSpeechContent(courseId: "${course.id}") }""")

        workOnMedia(course.record)
        answerQuiz(course.quiz, "wrong")
        answerQuiz(course.quiz)
        run("""{ findQuizzesByAssessmentIds(assessmentIds: ["${course.drawnQuiz}"]) { selectedQuestions { itemId } } }""") // drawn, but not answered
        learnFlashcards(course.cards)
        run(
            "mutation(\$input: LogFlashcardLearnedInput!) { logFlashcardLearned(input: \$input) { success } }",
            "input" to mapOf("flashcardId" to cardsOf(course.cards).first(), "successful" to false),
        )

        // files, of which one is not uploaded
        val solution = run("""mutation { uploadSolution(solution: {courseId: "${course.id}", submissionExerciseId: "${course.submission}"}) { id } }""").uuid("/uploadSolution/id")
        val file = "mutation(\$name: String!, \$size: Float!) { createSolutionFile(name: \$name, solutionId: \"$solution\", assessmentId: \"${course.submission}\", fileSize: \$size) { id uploadUrl } }"
        uploadFile(file, "name" to "$name.pdf", content = PDF + "Solution by $name".toByteArray())
        val missing = run(file, "name" to "Second part by $name.pdf", "size" to 10).uuid("/createSolutionFile/id")
        lecturer.run(
            """mutation { updateResult(result: {id: "$solution", assessmentId: "${course.submission}", courseId: "${course.id}", status: passed,
               results: [{itemId: "${course.task}", score: 8}]}) { id } }""",
        )

        // one diagram is graded, the next one a draft
        val diagrams = listOf(true, false).map { submit ->
            run(
                "mutation(\$diagram: UmlDiagramInput!) { mutateUmlExercise(assessmentId: \"${course.uml}\") { saveStudentSolution(studentId: \"$id\", diagram: \$diagram, submit: $submit) { id } } }",
                "diagram" to mapOf("diagramCode" to "classDiagram {\n    class(\"$name\")\n}"),
            ).uuid("/mutateUmlExercise/saveStudentSolution/id").also {
                if (submit) lecturer.run("""mutation { mutateUmlExercise(assessmentId: "${course.uml}") { gradeSolution(solutionId: "$it", points: 7, comment: "Good, $name") { id } } }""")
            }
        }
        val exercise = lecturer.run("""{ findAssignmentsByAssessmentIds(assessmentIds: ["${course.sheet}"]) { exercises { itemId } } }""").uuid("/findAssignmentsByAssessmentIds/0/exercises/0/itemId")
        lecturer.run("""mutation { saveGradings(assessmentId: "${course.sheet}", gradings: [{studentId: "$id", items: [{itemId: "$exercise", achievedCredits: 6}]}]) { studentId } }""")

        val started = run("""mutation { startProgrammingExercise(assessmentId: "${course.programming}") { id repository { id } } }""")["startProgrammingExercise"]
        push(app, started.uuid("/repository/id"))
        BuildAgent(app, lecturer).build(course.programming, passed = 3)

        // a question, an answer, an anonymous one, and votes
        val question = run("""mutation { createQuestionThread(thread: {forumId: "${course.forum}", title: "When?", question: {content: "When is the exam?"}}) { id question { id } } }""")
            .uuid("/createQuestionThread/id")
        fun answer(thread: UUID, more: String = "") = run("""mutation { addPost(post: {threadId: "$thread", content: "Thanks"$more}) { id } }""").uuid("/addPost/id")
        val posts = listOf(answer(course.thread), answer(course.thread, ", anonymous: true"), answer(question))
        run("""mutation { upvotePost(postId: "${course.thread.let { thread -> lecturer.run("{ thread(id: \"$thread\") { posts { id } } }").uuid("/thread/posts/0/id") }}") { id } }""")
        val reply = lecturer.run("""mutation { addPost(post: {threadId: "$question", content: "In July."}) { id } }""").uuid("/addPost/id")
        run("""mutation { downvotePost(postId: "$reply") { id } }""")
        run("""mutation { selectAnswer(postId: "$reply") { id } }""")

        // the assistant
        val turn = run("mutation(\$question: String!) { startTutorTurn(input: {courseId: \"${course.id}\", question: \$question}) { id chatId } }", "question" to "I am $name. What is a test?")
        await().until { // one answer at a time
            "RUNNING" !in run("""{ tutorChat(id: "${turn.uuid("/startTutorTurn/chatId")}") { turns { status } } }""").toString()
        }
        app.awaitTutor()
        run("mutation(\$question: String!) { sendMessage(userInput: \$question, courseId: \"${course.id}\") { answer } }", "question" to "$name again. And a unit test?")
        return listOf(question, solution, missing, started.uuid("/id"), started.uuid("/repository/id"), turn.uuid("/startTutorTurn/id"), turn.uuid("/startTutorTurn/chatId")) + diagrams + posts
    }

    private fun Client.push(app: Meitrex, repository: UUID) {
        val credential = run("""mutation { gitCredential(repositoryId: "$repository") { username token cloneUrl } }""")["gitCredential"]
        val authorization = Base64.getEncoder().encodeToString("${credential.text("/username")}:${credential.text("/token")}".toByteArray())
        val directory = Files.createTempDirectory("meitrex-clone")
        fun git(vararg arguments: String) {
            val process = ProcessBuilder("git", *arguments).directory(directory.toFile()).redirectErrorStream(true).apply {
                environment() += mapOf(
                    "GIT_CONFIG_GLOBAL" to "/dev/null", "GIT_CONFIG_NOSYSTEM" to "1", "GIT_TERMINAL_PROMPT" to "0",
                    "GIT_CONFIG_COUNT" to "1", "GIT_CONFIG_KEY_0" to "http.extraHeader", "GIT_CONFIG_VALUE_0" to "Authorization: Basic $authorization",
                    "GIT_AUTHOR_NAME" to "${person.firstName} ${person.lastName}", "GIT_AUTHOR_EMAIL" to person.email,
                    "GIT_COMMITTER_NAME" to "${person.firstName} ${person.lastName}", "GIT_COMMITTER_EMAIL" to person.email,
                )
            }.start()
            val output = process.inputReader().readText()
            assertThat(process.waitFor()).describedAs("git ${arguments.first()}: $output").isZero()
        }
        git("clone", "--quiet", "http://localhost:${app.port}${URI(credential.text("/cloneUrl")).path}", ".") // the port was not known at the start
        Files.writeString(directory.resolve("AUTHOR.txt"), "${person.firstName} ${person.lastName}")
        git("add", ".")
        git("commit", "--quiet", "--message", "Solution of ${person.firstName}")
        git("push", "--quiet", "origin", "HEAD")
        directory.toFile().deleteRecursively()
    }

    private val Client.nickname get() = "Nick" + person.lastName.removePrefix("Last")

    /** What does not belong to a course. */
    private fun Client.play() {
        run("mutation(\$name: String!) { setNickname(nickname: \$name) { id } }", "name" to nickname)
        run("""mutation { updateSettings(userId: "$id", input: {gamification: ADAPTIVE_GAMIFICATION_ENABLED, notification: {gamification: true, lecture: true}}) { gamification } }""")
        run("mutation { setCurrentUserWidgetSettings(settings: {numberOfRecommendations: 2, recommendationRefreshInterval: 3}) { numberOfRecommendations } }")
        run("mutation { sendRecommendationFeedback(category: CUSTOMIZATION, feedback: MORE_OFTEN) }")
        val statements = run("""{ __type(name: "HexadStatement") { enumValues { name } } }""").list("/__type/enumValues").map { it.text("/name") }
        run(
            "mutation(\$answers: [HexadAnswerInput!]!) { evaluatePlayerHexadScore(userId: \"$id\", input: {answers: \$answers}) { defaultInput } }",
            "answers" to statements.map { mapOf("statement" to it, "agreement" to 5) },
        )
        uploadPdf("Slides by ${person.firstName}.pdf", PDF + "Slides by ${person.lastName}".toByteArray())
        run("""mutation { buyItem(itemId: "$OCEAN_BREEZE") { unspentPoints } }""")
        run("mutation { lotteryRun { id } }") // after buying, because it may give the same item
        run("""mutation { equipItem(itemId: "$OCEAN_BREEZE") { unspentPoints } }""")
    }

    // --- search ---

    private fun Meitrex.tables() = jdbc.queryForList(
        "select format('%I.%I', schemaname, tablename) from pg_tables where schemaname not in ('information_schema', 'pg_catalog')", String::class.java,
    ).filterNotNull()

    /** All rows, by table, that contain one of [texts] in any column, also in JSON or in bytes. */
    private fun Meitrex.rowsWith(texts: Collection<String>): Map<String, List<String>> {
        val patterns = (texts + texts.map { it.toByteArray().toHexString() } + texts.map { it.replace("-", "") }).distinct().map { "%${it.replace("_", "\\_")}%" }.toTypedArray()
        return tables().associateWith { table ->
            jdbc.query({ it.prepareStatement("select t::text from $table t where t::text ilike any(?)").apply { setArray(1, it.createArrayOf("text", patterns)) } }) { row, _ -> row.getString(1) }.sorted()
        }.filterValues { it.isNotEmpty() }
    }

    /** Tables with a column that says whose row it is. */
    private fun Meitrex.tablesOfUsers() = jdbc.queryForList(
        """select format('%I.%I', table_schema, table_name) from information_schema.columns
           where table_schema not in ('information_schema', 'pg_catalog') and udt_name = 'uuid' and column_name ~ '(user|student|author|creator)_id|_by$'""",
        String::class.java,
    ).filterNotNull().toSet()

    private fun Map<String, List<String>>.containing(ids: Collection<UUID>) =
        mapValues { (_, rows) -> rows.filter { row -> ids.any { it.toString() in row } } }.filterValues { it.isNotEmpty() }

    private fun Map<String, List<String>>.describe() = map { (table, rows) -> "$table, ${rows.size} rows, for example ${rows.first().take(300)}" }

    private fun changes(what: String, before: Map<String, List<String>>, after: Map<String, List<String>>) = (before.keys + after.keys).flatMap { table ->
        val (old, new) = listOf(before, after).map { it[table].orEmpty() }
        (old - new.toSet()).map { "Of the $what, $table no longer has $it" } + (new - old.toSet()).map { "Of the $what, $table now has $it" }
    }

    private fun filesWith(texts: Collection<String>): List<String> =
        objectsWith(texts).map { "object $it" } +
            Files.walk(repositories).use { paths -> paths.filter { path -> texts.any { it in path.fileName.toString() } }.map { "git $it" }.toList() }

    /** What is still there after a while, because modules delete in the background. */
    private fun Meitrex.left(of: String, search: () -> List<String>): List<String> {
        settle()
        bean<RepositoryRemoval>().run() // which otherwise takes a minute
        val end = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        var found = search()
        while (found.isNotEmpty() && System.nanoTime() < end) {
            Thread.sleep(500)
            found = search()
        }
        return found.map { "Left of $of: $it" }
    }

    /** Stands in for a language model, one that repeats what it is told. */
    private class Model : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
            executor = Executors.newVirtualThreadPerTaskExecutor()
            createContext("/v1/chat/completions") { exchange ->
                exchange.use {
                    val request = json.readTree(it.requestBody)
                    val answer = "You said: " + request.list("/messages").last().at("/content").asString("").takeLast(200)
                    val streams = request.at("/stream").asBoolean(false)
                    val message = mapOf("role" to "assistant", "content" to answer)
                    val body = json.writeValueAsString(
                        mapOf(
                            "id" to "1", "object" to if (streams) "chat.completion.chunk" else "chat.completion", "created" to 1, "model" to "chat",
                            "choices" to listOf(mapOf("index" to 0, (if (streams) "delta" else "message") to message, "finish_reason" to "stop")),
                            "usage" to mapOf("prompt_tokens" to 10, "completion_tokens" to 10, "total_tokens" to 20),
                        ),
                    )
                    it.responseHeaders.add("Content-Type", if (streams) "text/event-stream" else "application/json")
                    it.sendResponseHeaders(200, 0)
                    it.responseBody.write((if (streams) "data: $body\n\ndata: [DONE]\n\n" else body).toByteArray())
                }
            }
            start()
        }
        val url = "http://localhost:${server.address.port}/v1"
        override fun close() = server.stop(0)
    }

    private companion object {
        const val OCEAN_BREEZE = "5db81920-0ab8-4ffd-aa79-2e5d2f3be9e3"

        const val ACCOUNTS = "\"user\".account"

        /** Tables of users that are still empty when the scenario looks. */
        val NOT_TRIED = setOf("course.former_member") // until somebody leaves
    }
}
