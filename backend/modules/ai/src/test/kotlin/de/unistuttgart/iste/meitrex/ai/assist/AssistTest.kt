package de.unistuttgart.iste.meitrex.ai.assist

import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.AiTest
import de.unistuttgart.iste.meitrex.ai.fake.FakeOpenAiServer.Reply
import de.unistuttgart.iste.meitrex.ai.tutor.Learner
import de.unistuttgart.iste.meitrex.ai.ingestion.JobKind
import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.contracts.ai.AiTask
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.HexadPlayerType
import de.unistuttgart.iste.meitrex.contracts.quiz.QuestionWithSolution
import de.unistuttgart.iste.meitrex.generated.dto.AssociationQuestion
import de.unistuttgart.iste.meitrex.generated.dto.ClozeBlankElement
import de.unistuttgart.iste.meitrex.generated.dto.ClozeQuestion
import de.unistuttgart.iste.meitrex.generated.dto.ClozeTextElement
import de.unistuttgart.iste.meitrex.generated.dto.ExactAnswerQuestion
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.MultipleChoiceAnswer
import de.unistuttgart.iste.meitrex.generated.dto.MultipleChoiceQuestion
import de.unistuttgart.iste.meitrex.generated.dto.NumericQuestion
import de.unistuttgart.iste.meitrex.generated.dto.Question
import de.unistuttgart.iste.meitrex.generated.dto.QuestionType
import de.unistuttgart.iste.meitrex.generated.dto.SelfAssessmentQuestion
import de.unistuttgart.iste.meitrex.generated.dto.SingleAssociation
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class AssistTest(@Autowired val events: DomainEvents, @Autowired val ai: AiApi, @Autowired val learner: Learner) : AiTest() {
    private val questionId = UUID.randomUUID()

    private fun hint(question: Question) = run {
        every { quizzes.questionWithSolution(questionId, match { it.id == student.id }) } returns QuestionWithSolution(course, question)
        api.asUser(student).document("mutation { generateHint(questionId: \"$questionId\") { hint } }").execute()
    }

    private val cloze = ClozeQuestion(
        listOf(ClozeTextElement("The complexity class is named after"), ClozeBlankElement("Edmonds")), emptyList(), listOf("Edmonds"), false, questionId, 1, QuestionType.CLOZE,
    )

    private fun choice(vararg answers: Pair<String, Boolean>) = MultipleChoiceQuestion(
        "Which structure is it?", answers.map { (text, isRight) -> MultipleChoiceAnswer(text, isRight, null, UUID.randomUUID()) }, 1, questionId, 1, QuestionType.MULTIPLE_CHOICE,
    )

    @Test
    fun `the solution of a question never reaches the model`() {
        ingest(openRecord, "Complexity classes describe effort")
        ingest(lockedRecord, "Complexity MARKERLOCKED")
        openAi.requests.clear()
        openAi.script += Reply.Text("Think of a class of problems.")
        hint(cloze).path("generateHint.hint").entity(String::class.java).isEqualTo("Think of a class of problems.")
        assertThat(openAi.requests.joinToString { it.raw }).contains("Complexity classes describe effort").doesNotContain("Edmonds").doesNotContain("MARKERLOCKED")

        openAi.requests.clear()
        openAi.script += Reply.Text("Look at the first letters.")
        val pairs = listOf(SingleAssociation("Zeta", "Alpha"), SingleAssociation("Beta", "Yota"))
        hint(AssociationQuestion("Match", pairs, listOf("Zeta", "Beta"), listOf("Alpha", "Yota"), questionId, 1, QuestionType.ASSOCIATION))
        assertThat(openAi.chatRequests().single().lastMessage).contains("Left:\n- Beta\n- Zeta\nRight:\n- Alpha\n- Yota")
    }

    @Test
    fun `a hint that gives the solution away is not shown`() {
        openAi.script += Reply.Text("It is Edmonds, of course.")
        openAi.script += Reply.Text("Remember who proposed polynomial time.")
        hint(cloze).path("generateHint.hint").entity(String::class.java).isEqualTo("Remember who proposed polynomial time.")
        repeat(2) { openAi.script += Reply.Text("edmonds!") }
        hint(cloze).path("generateHint.hint").entity(String::class.java).isEqualTo("No hint available.")
        settings.set(AiSettings.HINTS_PER_DAY.key, 1, null)
        hint(cloze).errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("AI_LIMIT_REACHED") }
    }

    @Test
    fun `every type of question is checked against its real solution`() {
        fun shows(question: Question, answer: String): Boolean {
            openAi.respond = { Reply.Text(answer) }
            return hint(question).path("generateHint.hint").entity(String::class.java).get() == answer
        }
        settings.set(AiSettings.HINTS_PER_DAY.key, 1000, null)
        settings.set(AiSettings.TOKENS_PER_DAY.key, 100_000_000, null)
        val stack = choice("Stack" to true, "Queue" to false, "Heap" to false)
        assertThat(shows(stack, "Think of plates on a table.")).isTrue()
        // whoever sees only wrong options in hints knows that they are wrong
        assertThat(shows(stack, "It is not a queue.")).isFalse()
        assertThat(shows(stack, "Stacks do this.")).isFalse()
        assertThat(shows(stack, "It is neither a queue nor a heap.")).isFalse()
        listOf("Yes" to "No", "always" to "never", "True" to "False", "Even" to "Odd").flatMap { (a, b) -> listOf(a to b, b to a) }.forEach { (right, wrong) ->
            val question = choice(right to true, wrong to false)
            val harmless = "There is no need to calculate. Yes, it is really true that this event never ends; always look at the last step."
            assertThat(shows(question, harmless)).describedAs("$question").isTrue()
            listOf(right, wrong).forEach { assertThat(shows(question, "The correct answer is not $it.")).describedAs("$question $it").isFalse() }
            listOf(right, wrong).forEach { assertThat(shows(question, "Think about \"$it\".")).describedAs("$question $it").isFalse() }
        }
        val gap = cloze.copy(additionalWrongAnswers = listOf("Dijkstra"))
        assertThat(shows(gap, "It was not Dijkstra.")).isFalse()
        val pairs = AssociationQuestion("Match", listOf(SingleAssociation("Zeta", "Alpha"), SingleAssociation("Beta", "Yota")), listOf("Zeta", "Beta"), listOf("Alpha", "Yota"), questionId, 1, QuestionType.ASSOCIATION)
        assertThat(shows(pairs, "Zeta goes with Alpha.")).isFalse()
        assertThat(shows(pairs, "Zeta does not go with Yota.")).isFalse()
        assertThat(shows(pairs, "Look at the place of Zeta.")).isTrue()
        assertThat(shows(choice("Yes" to false, "No" to true), "There is no need to calculate.")).isTrue()
        assertThat(openAi.chatRequests().last().lastMessage).contains("- No\n- Yes").doesNotContain("true")
        val exact = ExactAnswerQuestion("Which traversal uses a stack?", listOf("DFS", "depth-first search"), false, null, questionId, 1, QuestionType.EXACT_ANSWER)
        assertThat(shows(exact, "It goes deep before it goes wide.")).isTrue()
        assertThat(shows(exact, "This is dfs.")).isFalse()
        assertThat(shows(exact, "Depth first search is what you need.")).isFalse()
        val numeric = NumericQuestion("How many bytes?", 1024.0, 0.5, null, questionId, 1, QuestionType.NUMERIC)
        assertThat(shows(numeric, "It is a power of 2, less than 2000.")).isTrue()
        listOf("It is 1024.", "It is 1,024 bytes.", "Es sind 1.024 Bytes").forEach { assertThat(shows(numeric, it)).describedAs(it).isFalse() }
        val self = SelfAssessmentQuestion("Why?", "Because the tree is balanced. Rotations keep it so.", questionId, 1, QuestionType.SELF_ASSESSMENT)
        assertThat(shows(self, "What keeps the height small?")).isTrue()
        assertThat(shows(self, "Remember: because the tree is balanced.")).isFalse()
    }

    @Test
    fun `a question the student may not see costs nothing`() {
        every { quizzes.questionWithSolution(any(), any()) } throws InvalidInputException("This content is not open yet.", "NOT_AVAILABLE")
        api.asUser(student).document("mutation { generateHint(questionId: \"$questionId\") { hint } }").execute()
            .errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("NOT_AVAILABLE") }
        assertThat(openAi.requests).isEmpty()
    }

    @Test
    fun `feedback after a quiz knows the result but not the answers and reaches only its student`() {
        val item = UUID.randomUUID()
        every { contents.itemsByIds(listOf(item)) } returns listOf(Item(item, listOf(Skill(UUID.randomUUID(), "Recursion", "CS", false)), emptyList()))
        val received = CopyOnWriteArrayList<String>()
        val subscription = api.asUser(student).document("subscription { proactiveFeedbackAdded(userId: \"${student.id}\") { feedbackText } }").executeSubscription()
            .toFlux("proactiveFeedbackAdded.feedbackText", String::class.java).subscribe { received += it }
        val event = ContentProgressedEvent(
            student.id, open.id, success = true, correctness = 0.8, responses = listOf(ContentProgressedEvent.Response(item, 0f)), contentType = ContentProgressedEvent.ContentType.QUIZ,
        )
        openAi.script += Reply.Text("Well done!")
        events.publish(event)
        await().untilAsserted { assertThat(jobState(event.eventId, JobKind.PROACTIVE_FEEDBACK)).isEqualTo("QUEUED") }
        work()
        await().untilAsserted { assertThat(received).containsExactly("Well done!") }
        subscription.dispose()
        assertThat(openAi.chatRequests().single().lastMessage).contains("80 %", "Recursion", "Hashing")

        val other = userInCourse(course)
        assertThat(runCatching { api.asUser(other).document("subscription { proactiveFeedbackAdded(userId: \"${student.id}\") { id } }").executeSubscription().toFlux().blockFirst(java.time.Duration.ofSeconds(1)) }.isFailure).isTrue()
        api.asUser(other).document("{ allProactiveFeedback { id } }").execute().path("allProactiveFeedback").entityList(Any::class.java).hasSize(0)
        api.asUser(student).document("{ latestProactiveFeedback }").execute().path("latestProactiveFeedback").valueIsNull()
        api.asUser(student).document("{ proactiveFeedback(assessmentId: \"${open.id}\") { correctness } }").execute().path("proactiveFeedback.correctness").entity(Double::class.java).isEqualTo(0.8)
    }

    @Test
    fun `two player types are combined unless they contradict each other`() {
        fun styles(vararg types: HexadPlayerType): List<String> {
            every { gamification.playerTypes(student.id) } returns types.toSet()
            return learner.style(student.id, course).lines().filter { it.isNotEmpty() }
        }
        assertThat(styles()).isEmpty()
        assertThat(styles(HexadPlayerType.PLAYER)).hasSize(1)
        assertThat(styles(HexadPlayerType.PLAYER, HexadPlayerType.DISRUPTOR)).hasSize(2)
        assertThat(styles(HexadPlayerType.FREE_SPIRIT, HexadPlayerType.ACHIEVER)).isEqualTo(styles(HexadPlayerType.ACHIEVER))
        every { gamification.playerTypes(student.id) } returns setOf(HexadPlayerType.PHILANTHROPIST, HexadPlayerType.SOCIALISER)
        assertThat(learner.forPlayerTypes(student.id, course) { "the same" }).isEqualTo("the same")
    }

    private val points = """{"type":"object","required":["points"],"properties":{"points":{"type":"integer"}}}"""

    @Test
    fun `other modules get checked answers or null`() {
        val task = AiTask("uml-feedback", "Rate this.", "a diagram", points)
        openAi.script += Reply.Text("<think>hm</think>```json\n{\"points\": \"many\"}\n```")
        openAi.script += Reply.Text("""{"points": 4}""")
        assertThat(ai.complete(task)).isEqualTo("""{"points":4}""")
        assertThat(openAi.chatRequests()).hasSize(2).allMatch { it.model == "chat" }
        assertThat(openAi.chatRequests().last().lastMessage).contains("points must be of type integer")
        openAi.respond = { Reply.Text("no JSON at all") }
        assertThat(ai.complete(task)).isNull()
        openAi.respond = { Reply.Error(500) }
        assertThat(ai.complete(AiTask("greeting", "x", "y"))).isNull()
        openAi.respond = { Reply.Text("Hello") }
        assertThat(ai.complete(AiTask("greeting", "x", "y"))).isEqualTo("Hello")
        assertThat(openAi.chatRequests().last().model).isEqualTo("utility")
        settings.set(AiSettings.ENABLED.key, false, null)
        assertThat(ai.enabled).isFalse()
        assertThat(ai.complete(task)).isNull()
    }

    @Test
    fun `a used up budget is no reason to change the request`() {
        openAi.respond = { Reply.Error(400, "Budget has been exceeded! Current cost: 5.1, Max budget: 5.0") }
        assertThat(ai.complete(AiTask("uml-feedback", "Rate this.", "a diagram", points))).isNull()
        assertThat(openAi.chatRequests()).hasSize(1)
    }

    @Test
    fun `gateways without structured output get the schema in the prompt`() {
        openAi.supportsSchemas = false
        settings.set("ai.model.chat", "simple-model", null)
        openAi.respond = { Reply.Text("""Here it is: {"points": 2}""") }
        val task = AiTask("uml-feedback", "Rate this.", "a diagram", points)
        repeat(2) { assertThat(ai.complete(task)).isEqualTo("""{"points":2}""") }
        assertThat(openAi.chatRequests().map { it.schemaName }).containsExactly("uml-feedback", "uml-feedback", null, null) // the second time without temperature, which may be to blame as well
        assertThat(openAi.chatRequests().last().lastMessage).contains("JSON schema")
    }

    @Test
    fun `hints at the same time cannot pass the limit together`() {
        settings.set(AiSettings.HINTS_PER_DAY.key, 1, null)
        openAi.respond = { Reply.Text("Think again.", delayMillis = 100) }
        val refused = Executors.newVirtualThreadPerTaskExecutor().use { threads ->
            (1..8).map { threads.submit<Int> { var errors = 0; hint(cloze).errors().satisfy { errors = it.size }; errors } }.sumOf { it.get() }
        }
        assertThat(refused).isEqualTo(7)
    }

    @Test
    fun `everything a student causes counts towards the token limit`() {
        settings.set(AiSettings.TOKENS_PER_DAY.key, 20_000, null)
        use(19_999, userId = student.id)
        assertThat(ai.complete(AiTask("greeting", "x", "y", userId = student.id))).isNotNull()
        openAi.requests.clear()
        assertThat(ai.complete(AiTask("greeting", "x", "y", userId = student.id))).isNull()
        val event = ContentProgressedEvent(student.id, open.id, success = true, correctness = 0.8, contentType = ContentProgressedEvent.ContentType.QUIZ)
        events.publish(event)
        await().untilAsserted { assertThat(jobState(event.eventId, JobKind.PROACTIVE_FEEDBACK)).isEqualTo("QUEUED") }
        work()
        assertThat(jobState(event.eventId, JobKind.PROACTIVE_FEEDBACK)).isEqualTo("DONE")
        assertThat(openAi.requests).isEmpty()
        assertThat(ai.complete(AiTask("greeting", "x", "y"))).isNotNull() // nobody's
    }

    @Test
    fun `feedback that arrived by subscription is not shown again`() {
        fun finishQuiz() = ContentProgressedEvent(student.id, open.id, success = true, correctness = 0.8, contentType = ContentProgressedEvent.ContentType.QUIZ).let { event ->
            events.publish(event)
            await().untilAsserted { assertThat(jobState(event.eventId, JobKind.PROACTIVE_FEEDBACK)).isEqualTo("QUEUED") }
            work()
        }
        val received = CopyOnWriteArrayList<String>()
        val subscription = api.asUser(student).document("subscription { proactiveFeedbackAdded(userId: \"${student.id}\") { feedbackText } }").executeSubscription()
            .toFlux("proactiveFeedbackAdded.feedbackText", String::class.java).subscribe { received += it }
        finishQuiz()
        await().until { received.isNotEmpty() }
        subscription.dispose()
        api.asUser(student).document("{ latestProactiveFeedback }").execute().path("latestProactiveFeedback").valueIsNull()
        finishQuiz()
        api.asUser(student).document("{ latestProactiveFeedback }").execute().path("latestProactiveFeedback").entity(String::class.java).isNotEqualTo("")
    }

    @Test
    fun `a request that is refused for another reason does not end structured output`() {
        settings.set("ai.model.chat", "structured-model", null)
        val task = AiTask("uml-feedback", "Rate this.", "a diagram", points)
        openAi.respond = { Reply.Error(400, "something is wrong") }
        assertThat(ai.complete(task)).isNull()
        openAi.respond = openAi::dutiful
        openAi.requests.clear()
        assertThat(ai.complete(task)).isEqualTo("""{"points":1}""")
        assertThat(openAi.chatRequests().single().schemaName).isEqualTo("uml-feedback")
    }

    @Test
    fun `does without the temperature if a model refuses it`() {
        settings.set("ai.model.chat", "no-temperature", null)
        openAi.acceptsTemperature = false
        val task = AiTask("uml-feedback", "Rate this.", "a diagram", points)
        repeat(2) { assertThat(ai.complete(task)).isEqualTo("""{"points":1}""") }
        assertThat(openAi.chatRequests().map { it.schemaName to it.body.has("temperature") })
            .containsExactly("uml-feedback" to true, "uml-feedback" to false, "uml-feedback" to false)
    }

    @Test
    fun `a role may think less, unless its model refuses that`() {
        fun efforts() = openAi.chatRequests().map { it.body.path("reasoning_effort").asString("") to it.body.has("temperature") }
        ai.complete(AiTask("greeting", "x", "y"))
        ai.complete(AiTask("uml-feedback", "Rate this.", "a diagram", points)) // the chat model decides itself
        assertThat(efforts()).containsExactly("none" to false, "" to true)

        openAi.requests.clear()
        settings.set("ai.model.utility", "no-reasoning", null)
        openAi.acceptsReasoning = false
        repeat(2) { assertThat(ai.complete(AiTask("greeting", "x", "y"))).isNotNull() }
        assertThat(efforts().map { it.first }).containsExactly("none", "", "")
    }

    @Test
    fun `a stream that begins with an error is asked for again`() {
        openAi.respond = { Reply.Text("Hello") }
        openAi.script += Reply.ErrorInStream()
        assertThat(ai.complete(AiTask("greeting", "x", "y"))).isEqualTo("Hello")
        assertThat(openAi.chatRequests()).hasSize(2)
        openAi.requests.clear()
        openAi.script += Reply.Broken("Hel") // something has arrived: this may have cost money
        assertThat(ai.complete(AiTask("greeting", "x", "y"))).isNull()
        assertThat(openAi.chatRequests()).hasSize(1)
    }

    @Test
    fun `usage is recorded without text`() {
        ai.complete(AiTask("greeting", "x", "y", userId = student.id, courseId = course))
        assertThat(jdbc.sql("select task || ' ' || role || ' ' || model || ' ' || outcome || ' ' || completion_tokens from ai.usage where user_id = :id").param("id", student.id).query(String::class.java).single())
            .isEqualTo("greeting UTILITY utility OK 20")
    }
}
