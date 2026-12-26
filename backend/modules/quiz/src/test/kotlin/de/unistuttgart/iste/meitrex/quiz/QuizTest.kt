package de.unistuttgart.iste.meitrex.quiz

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.quiz.QuizApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ClozeQuestion
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.QuizAssessment
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

private const val ITEM = "{associatedSkills: [], associatedBloomLevels: [APPLY]}"

private const val ALL_FIELDS = """
    __typename itemId number type hint
    ... on MultipleChoiceQuestion { text numberOfCorrectAnswers answers { answerId answerText correct feedback } }
    ... on ClozeQuestion { clozeElements { __typename ... on ClozeTextElement { text } ... on ClozeBlankElement { correctAnswer feedback } }
        additionalWrongAnswers allBlanks showBlanksList }
    ... on AssociationQuestion { text leftSide rightSide correctAssociations { left right feedback } }
    ... on ExactAnswerQuestion { text correctAnswers caseSensitive feedback }
    ... on NumericQuestion { text correctAnswer tolerance feedback }
    ... on SelfAssessmentQuestion { text solutionSuggestion }
"""

@ModuleTest
class QuizTest(
    @Autowired val api: GraphQlApi,
    @Autowired val published: PublishedEvents,
    @Autowired val events: DomainEvents,
    @Autowired val settings: SettingsService,
    @Autowired val jdbc: JdbcTemplate,
    @Autowired val quizApi: QuizApi,
) {
    @MockkBean
    lateinit var content: ContentApi

    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    private val course = UUID.randomUUID()
    private val chapter = UUID.randomUUID()
    private val quizId = UUID.randomUUID()
    private val admin = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
    private val student = userInCourse(course)

    @BeforeEach
    fun setUp() {
        every { courses.courseIdOfChapter(chapter) } returns course
        every { content.createAssessment(course, any()) } returns assessment()
        every { content.deleteContent(any()) } just Runs
        unlock(true)
        every { content.addItem(any(), any()) } answers { Item(UUID.randomUUID(), emptyList(), emptyList()) }
        every { content.updateItem(any(), any()) } answers { Item(secondArg<de.unistuttgart.iste.meitrex.generated.dto.ItemInput>().id!!, emptyList(), emptyList()) }
    }

    private fun unlock(open: Boolean) {
        every { content.isAvailableToBeWorkedOn(quizId, any()) } returns open
        every { content.contentIdsAvailableTo(any(), listOf(course)) } returns if (open) listOf(quizId) else emptyList()
    }

    /** The test database is emptied after each test, but settings are cached. */
    @AfterEach
    fun resetSettings() = settings.all.forEach { setting ->
        if (setting.overridableInCourse) settings.reset(setting.key, course)
        settings.reset(setting.key, null)
    }

    private fun letClientsReport() {
        settings.set(SERVER_SIDE_CORRECTION.key, false, course)
        settings.set(CLIENT_REPORTED_RESULTS.key, true, null)
    }

    private fun assessment(): QuizAssessment {
        val progress = UserProgressData(userId = admin.id, contentId = quizId, log = emptyList(), isLearned = false, isDueForReview = false)
        return QuizAssessment(
            assessmentMetadata = AssessmentMetadata(1, emptyList(), null, false),
            id = quizId,
            metadata = ContentMetadata("Quiz", ContentType.QUIZ, OffsetDateTime.now(), 1, chapter, course, emptyList()),
            userProgressData = progress,
            progressDataForUser = progress,
            items = emptyList(),
            isAvailableToBeWorkedOn = true,
            required = false,
        )
    }

    private fun run(user: LoggedInUser, document: String): GraphQlTester.Response = api.asUser(user).document(document).execute()

    private fun GraphQlTester.Response.failsWith(message: String, code: String? = null) {
        errors().satisfy { errors ->
            assertThat(errors.map { it.message }).anyMatch { message in it.orEmpty() }
            if (code != null) assertThat(errors.map { it.extensions["code"] }).containsExactly(code)
        }
    }

    private fun createQuiz(required: Int = 1, mode: String = "ORDERED", selected: Int? = null, user: LoggedInUser = admin, type: String = "QUIZ") = run(
        user,
        """mutation { createQuizAssessment(
            assessmentInput: {
                metadata: {name: "Quiz", type: $type, suggestedDate: "2026-01-01T00:00:00Z", rewardPoints: 1, chapterId: "$chapter"}
                assessmentMetadata: {skillPoints: 1, skillTypes: [APPLY]}
            }
            quizInput: {requiredCorrectAnswers: $required, questionPoolingMode: $mode, numberOfRandomlySelectedQuestions: $selected}
        ) { id quiz { assessmentId courseId requiredCorrectAnswers questionPool { itemId } } } }""",
    )

    private fun mutate(fields: String, user: LoggedInUser = admin) = run(user, """mutation { mutateQuiz(assessmentId: "$quizId") { $fields } }""")

    private fun add(type: String, input: String): UUID =
        mutate("""add${type}Question(assessmentId: "$quizId", item: $ITEM, questionInput: $input) { modifiedQuestion { itemId } }""")
            .path("mutateQuiz.add${type}Question.modifiedQuestion.itemId").entity(UUID::class.java).get()

    private val multipleChoice = """{text: "MC text", hint: "MC hint", answers: [
        {answerText: "MC right", correct: true, feedback: "MC feedback"}, {answerText: "MC wrong", correct: false}]}"""
    private val cloze = """{hint: "C hint", additionalWrongAnswers: ["C wrong"], clozeElements: [
        {type: TEXT, text: "C text"}, {type: BLANK, correctAnswer: "C right", feedback: "C feedback"}]}"""
    private val association = """{text: "A text", hint: "A hint", correctAssociations: [
        {left: "L1", right: "R1", feedback: "A feedback"}, {left: "L2", right: "R2"}]}"""
    private val exact = """{text: "E text", hint: "E hint", correctAnswers: ["E right"], feedback: "E feedback"}"""
    private val numeric = """{text: "N text", hint: "N hint", correctAnswer: 42.5, tolerance: 0.5, feedback: "N feedback"}"""
    private val self = """{text: "S text", hint: "S hint", solutionSuggestion: "S solution"}"""

    private fun addAllTypes() = listOf(
        add("MultipleChoice", multipleChoice), add("Cloze", cloze), add("Association", association),
        add("ExactAnswer", exact), add("Numeric", numeric), add("SelfAssessment", self),
    )

    private fun questions(user: LoggedInUser): List<Map<String, Any?>> = run(
        user, """{ findQuizzesByAssessmentIds(assessmentIds: ["$quizId"]) { solutionsHidden selectedQuestions { $ALL_FIELDS } } }""",
    ).path("findQuizzesByAssessmentIds[0].selectedQuestions").entity(List::class.java).get().map {
        @Suppress("UNCHECKED_CAST")
        it as Map<String, Any?>
    }

    private fun numbers() = run(admin, """{ findQuizzesByAssessmentIds(assessmentIds: ["$quizId"]) { questionPool { itemId number } } }""")
        .path("findQuizzesByAssessmentIds[0].questionPool[*].itemId").entityList(UUID::class.java).get()

    @Test
    fun `creating an assessment creates the quiz and notifies the course`() {
        createQuiz(required = 3).path("createQuizAssessment.quiz.requiredCorrectAnswers").entity(Int::class.java).isEqualTo(3)
        val notification = published.of<NotificationEvent>().single()
        assertThat(notification.courseId).isEqualTo(course)
        assertThat(notification.title).isEqualTo("New quiz: Quiz")
        assertThat(notification.link).isEqualTo("/courses/$course/quiz/$quizId")
    }

    @Test
    fun `only administrators create, change and delete quizzes`() {
        createQuiz(user = userInCourse(course, UserRoleInCourse.TUTOR)).failsWith("required role")
        createQuiz(type = "FLASHCARDS").failsWith("must be QUIZ")
        verify(exactly = 0) { content.createAssessment(any(), any()) }
        createQuiz()
        val stranger = userInCourse(UUID.randomUUID(), UserRoleInCourse.ADMINISTRATOR)
        listOf(student, userInCourse(course, UserRoleInCourse.TUTOR), stranger).forEach { user ->
            mutate("setRequiredCorrectAnswers(requiredCorrectAnswers: 0) { assessmentId }", user).failsWith("no access to course")
            run(user, """mutation { deleteQuiz(assessmentId: "$quizId") }""").failsWith("no access to course")
        }
        mutate("""addNumericQuestion(assessmentId: "${UUID.randomUUID()}", item: $ITEM, questionInput: $numeric) { assessmentId }""")
            .failsWith("must be the one given to mutateQuiz")
    }

    @Test
    fun `quizzes are found in order, with null for unknown and inaccessible ones`() {
        createQuiz()
        val query = """{ findQuizzesByAssessmentIds(assessmentIds: ["${UUID.randomUUID()}", "$quizId"]) { assessmentId } }"""
        run(student, query).path("findQuizzesByAssessmentIds[0]").valueIsNull()
            .path("findQuizzesByAssessmentIds[1].assessmentId").entity(UUID::class.java).isEqualTo(quizId)
        run(userInCourse(UUID.randomUUID()), query).path("findQuizzesByAssessmentIds[1]").valueIsNull()
    }

    @Test
    fun `questions of all types keep what was entered`() {
        createQuiz()
        addAllTypes()
        val (mc, c, a, e, n) = questions(admin)
        assertThat(mc["answers"].toString()).contains("MC right, correct=true, feedback=MC feedback", "MC wrong, correct=false")
        assertThat(mc).containsEntry("numberOfCorrectAnswers", 1).containsEntry("hint", "MC hint").containsEntry("number", 1)
        assertThat(c["clozeElements"].toString()).contains("text=C text", "correctAnswer=C right, feedback=C feedback")
        assertThat(c["allBlanks"] as List<*>).containsExactlyInAnyOrder("C wrong", "C right")
        assertThat(a["correctAssociations"].toString()).contains("left=L1, right=R1, feedback=A feedback", "left=L2, right=R2")
        assertThat(a["leftSide"] as List<*>).containsExactlyInAnyOrder("L1", "L2")
        assertThat(e).containsEntry("correctAnswers", listOf("E right")).containsEntry("caseSensitive", false)
        assertThat(n).containsEntry("correctAnswer", 42.5).containsEntry("tolerance", 0.5)
        assertThat(questions(admin)[5]).containsEntry("solutionSuggestion", "S solution").containsEntry("type", "SELF_ASSESSMENT")
    }

    @Test
    fun `rich text may be sent as JSON as well`() {
        createQuiz()
        add("Numeric", """{text: [{children: [{text: "structured"}]}], correctAnswer: 1, tolerance: 1}""")
        assertThat(questions(admin).single()["text"].toString()).contains("structured")
        assertThat(published.of<AssessmentContentMutatedEvent>().last().taskInformationList.single().publicText).endsWith("Question: structured")
    }

    @Test
    fun `names the pictures in all its texts, so that they can be opened with the quiz`() {
        createQuiz()
        val pictures = mutableListOf<UUID>()
        fun id() = UUID.randomUUID().also(pictures::add)
        fun p() = """"[{\"type\":\"mediaRecord\",\"id\":\"${id()}\",\"children\":[{\"text\":\"\"}]}]""""
        add("MultipleChoice", """{text: ${p()}, hint: ${p()}, answers: [{answerText: ${p()}, correct: true, feedback: ${p()}}, {answerText: ${p()}, correct: false, feedback: ${p()}}]}""")
        add("Cloze", """{clozeElements: [{type: TEXT, text: ${p()}}, {type: BLANK, correctAnswer: "a", feedback: ${p()}}], showBlanksList: true, hint: ${p()}}""")
        add("Association", """{text: ${p()}, hint: ${p()}, correctAssociations: [{left: ${p()}, right: ${p()}, feedback: ${p()}}, {left: ${p()}, right: ${p()}, feedback: ${p()}}]}""")
        add("ExactAnswer", """{text: ${p()}, hint: ${p()}, feedback: ${p()}, correctAnswers: ["a"], caseSensitive: false}""")
        add("Numeric", """{text: ${p()}, hint: ${p()}, feedback: ${p()}, correctAnswer: 1, tolerance: 1}""")
        add("SelfAssessment", """{text: ${p()}, hint: ${p()}, solutionSuggestion: ${p()}}""")
        // the browser sends strings of JSON as above, others may send JSON
        add("Numeric", """{text: [{children: [{type: "mediaRecord", id: "${id()}", children: [{text: ""}]}]}], correctAnswer: 1, tolerance: 1}""")
        assertThat(published.of<AssessmentContentMutatedEvent>().last().embeddedMediaRecordIds).containsExactlyInAnyOrderElementsOf(pictures)
        add("Numeric", """{text: "${UUID.randomUUID()}", correctAnswer: 1, tolerance: 1}""")
        assertThat(published.of<AssessmentContentMutatedEvent>().last().embeddedMediaRecordIds).describedAs("an id is no picture").hasSameSizeAs(pictures)
    }

    @Test
    fun `students get questions without solutions`() {
        createQuiz()
        addAllTypes()
        run(student, """{ findQuizzesByAssessmentIds(assessmentIds: ["$quizId"]) { solutionsHidden } }""")
            .path("findQuizzesByAssessmentIds[0].solutionsHidden").entity(Boolean::class.java).isEqualTo(true)
        val seen = questions(student)
        assertThat(seen.toString()).doesNotContain("feedback=MC", "feedback=C", "feedback=A", "feedback=E", "feedback=N", "correct=true", "E right", "42.5")
        assertThat(seen[1]["clozeElements"].toString()).doesNotContain("C right")
        assertThat(seen[1]["allBlanks"] as List<*>).containsExactlyInAnyOrder("C wrong", "C right")
        assertThat(seen[1]["additionalWrongAnswers"] as List<*>).isEmpty()
        assertThat(seen[2]["correctAssociations"] as List<*>).isEmpty()
        assertThat(seen[2]["rightSide"] as List<*>).containsExactlyInAnyOrder("R1", "R2")
        assertThat(questions(userInCourse(course, UserRoleInCourse.TUTOR)).toString()).contains("E right")

        settings.set(SERVER_SIDE_CORRECTION.key, false, course)
        assertThat(questions(student).toString()).contains("E right", "correct=true")
    }

    @Test
    fun `a cloze with free text does not list the blanks for students`() {
        createQuiz()
        add("Cloze", """{showBlanksList: false, clozeElements: [{type: BLANK, correctAnswer: "secret"}]}""")
        assertThat(questions(student).toString()).doesNotContain("secret")
        assertThat(questions(admin).toString()).contains("secret")
    }

    @Test
    fun `invalid questions are refused`() {
        createQuiz()
        fun refuse(type: String, input: String, message: String) =
            mutate("""add${type}Question(assessmentId: "$quizId", item: $ITEM, questionInput: $input) { assessmentId }""").failsWith(message)
        refuse("MultipleChoice", """{text: "", answers: [{answerText: "a", correct: false}, {answerText: "b", correct: false}]}""", "At least one answer must be correct")
        refuse("MultipleChoice", """{text: "", answers: [{answerText: "a", correct: true}]}""", "at least two answers")
        refuse("Cloze", """{clozeElements: [{type: TEXT, text: "a"}]}""", "at least one blank")
        refuse("Cloze", """{clozeElements: [{type: BLANK}]}""", "correct answer is required")
        refuse("Cloze", """{clozeElements: [{type: BLANK, correctAnswer: "a", text: "b"}]}""", "Text is not allowed")
        refuse("Cloze", """{clozeElements: [{type: TEXT, text: "b", feedback: "c"}, {type: BLANK, correctAnswer: "a"}]}""", "cannot have feedback")
        refuse("Association", """{text: "", correctAssociations: [{left: "a", right: "1"}, {left: "b", right: "1"}]}""", "unique values")
        refuse("Numeric", """{text: "", correctAnswer: 1, tolerance: 0}""", "greater than zero")
        add("Numeric", numeric)
        refuse("Numeric", """{number: 1, text: "", correctAnswer: 1, tolerance: 1}""", "number 1 is already used")
        verify(exactly = 1) { content.addItem(any(), any()) }
    }

    @Test
    fun `associations with the same entry twice on one side are refused, also on update`() {
        createQuiz()
        val question = add("Association", association)
        val twiceLeft = """correctAssociations: [{left: "a", right: "1"}, {left: "a", right: "2"}]"""
        val twiceRight = """correctAssociations: [{left: "a", right: "1"}, {left: "b", right: "1"}]"""
        listOf(twiceLeft, twiceRight).forEach { pairs ->
            mutate("""addAssociationQuestion(assessmentId: "$quizId", item: $ITEM, questionInput: {text: "", $pairs}) { assessmentId }""")
                .failsWith("unique values")
            mutate(
                """updateAssociationQuestion(assessmentId: "$quizId", item: $ITEM, questionInput: {itemId: "$question", text: "", $pairs}) { assessmentId }""",
            ).failsWith("unique values")
        }
        assertThat(questions(admin).single()["leftSide"] as List<*>).containsExactlyInAnyOrder("L1", "L2")
    }

    @Test
    fun `nothing is stored if the item cannot be created`() {
        createQuiz()
        every { content.addItem(any(), any()) } throws IllegalStateException("no")
        mutate("""addNumericQuestion(assessmentId: "$quizId", item: $ITEM, questionInput: $numeric) { assessmentId }""").failsWith("Something went wrong")
        assertThat(numbers()).isEmpty()
    }

    @Test
    fun `updating a question updates its item and keeps its place`() {
        createQuiz()
        val (first, second) = listOf(add("Numeric", numeric), add("Numeric", numeric))
        fun update(type: String, id: UUID, itemId: UUID?, input: String) = mutate(
            """update${type}Question(assessmentId: "$quizId", item: {${itemId?.let { "id: \"$it\"," }.orEmpty()} associatedSkills: [], associatedBloomLevels: []},
                questionInput: {itemId: "$id", $input}) { modifiedQuestion { itemId number ... on NumericQuestion { correctAnswer } } }""",
        )
        update("Numeric", first, first, """text: "new", correctAnswer: 7, tolerance: 1""")
            .path("mutateQuiz.updateNumericQuestion.modifiedQuestion.correctAnswer").entity(Double::class.java).isEqualTo(7.0)
            .path("mutateQuiz.updateNumericQuestion.modifiedQuestion.number").entity(Int::class.java).isEqualTo(1)
        verify { content.updateItem(quizId, match { it.id == first }) }
        assertThat(numbers()).containsExactly(first, second)

        update("Numeric", first, second, """text: "new", correctAnswer: 7, tolerance: 1""").failsWith("does not belong")
        update("SelfAssessment", first, null, """text: "new", solutionSuggestion: "x" """).failsWith("type of a question cannot be changed")
        update("Numeric", UUID.randomUUID(), null, """text: "new", correctAnswer: 7, tolerance: 1""").failsWith("not found in quiz")
    }

    @Test
    fun `removing and switching questions renumbers them`() {
        createQuiz()
        val (a, b, c) = List(3) { add("Numeric", numeric) }
        mutate("switchQuestions(firstNumber: 1, secondNumber: 3) { questionPool { itemId } }")
            .path("mutateQuiz.switchQuestions.questionPool[*].itemId").entityList(UUID::class.java).containsExactly(c, b, a)
        assertThat(numbers()).containsExactly(c, b, a)
        mutate("removeQuestion(number: 1) { questionPool { number } }")
            .path("mutateQuiz.removeQuestion.questionPool[*].number").entityList(Int::class.java).containsExactly(1, 2)
        assertThat(numbers()).containsExactly(b, a)
        assertThat(published.of<ItemChangeEvent>()).containsExactly(ItemChangeEvent(c, CrudOperation.DELETE))
        mutate("removeQuestion(number: 9) { assessmentId }").failsWith("number 9 not found")
    }

    @Test
    fun `several questions can be added in one request`() {
        createQuiz()
        val field = """addNumericQuestion(assessmentId: "$quizId", item: $ITEM, questionInput: $numeric) { assessmentId }"""
        mutate((1..4).joinToString("\n") { "q$it: $field" }).path("mutateQuiz").hasValue()
        assertThat(numbers()).hasSize(4)
        assertThat(jdbc.queryForList("select number from quiz.question order by number", Int::class.java)).containsExactly(1, 2, 3, 4)
    }

    @Test
    fun `the published text contains no answers and no hints`() {
        createQuiz()
        val ids = addAllTypes()
        val event = published.of<AssessmentContentMutatedEvent>().last()
        assertThat(event.assessmentType).isEqualTo(AssessmentType.QUIZ)
        assertThat(event.taskInformationList.map { it.taskId }).isEqualTo(ids)
        assertThat(event.taskInformationList.map { it.publicText }.toString())
            .contains("MC text", "C text ___", "A text", "E text", "N text", "S text")
            .doesNotContain("right", "wrong", "hint", "feedback", "L1", "R1", "42", "S solution")
    }

    @Test
    fun `a random quiz selects the given number of questions`() {
        createQuiz(mode = "RANDOM", selected = 2)
        repeat(3) { add("Numeric", numeric) }
        assertThat(questions(student)).hasSize(2)
        mutate("setNumberOfRandomlySelectedQuestions(numberOfRandomlySelectedQuestions: 9) { selectedQuestions { itemId } }")
            .path("mutateQuiz.setNumberOfRandomlySelectedQuestions.selectedQuestions").entityList(Any::class.java).hasSize(3)
        mutate("setQuestionPoolingMode(questionPoolingMode: ORDERED) { questionPoolingMode }")
            .path("mutateQuiz.setQuestionPoolingMode.questionPoolingMode").entity(String::class.java).isEqualTo("ORDERED")
    }

    private fun log(results: List<Pair<UUID, Boolean>>, user: LoggedInUser = student, hint: Boolean = false) = run(
        user,
        """mutation { logQuizCompleted(input: {quizId: "$quizId", completedQuestions: [${
            results.joinToString { """{questionId: "${it.first}", correct: ${it.second}, usedHint: $hint}""" }
        }]}) { success correctness hintsUsed } }""",
    )

    @Test
    fun `a result reported by the client becomes progress`() {
        letClientsReport()
        createQuiz(required = 2)
        val (a, b) = List(2) { add("Numeric", numeric) }
        log(listOf(a to true, b to false), hint = true).path("logQuizCompleted.success").entity(Boolean::class.java).isEqualTo(false)
            .path("logQuizCompleted.correctness").entity(Double::class.java).isEqualTo(0.5)
            .path("logQuizCompleted.hintsUsed").entity(Int::class.java).isEqualTo(2)
        assertThat(published.of<ContentProgressedEvent>()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("eventId").containsExactly(
            ContentProgressedEvent(
                student.id, quizId, success = false, correctness = 0.5, hintsUsed = 2,
                responses = listOf(ContentProgressedEvent.Response(a, 1f), ContentProgressedEvent.Response(b, 0f)),
                contentType = ContentProgressedEvent.ContentType.QUIZ,
            ),
        )
        assertThat(jdbc.queryForObject("select count(*) from quiz.question_result where correct and user_id = ?", Int::class.java, student.id)).isEqualTo(1)
    }

    @Test
    fun `impossible results are refused`() {
        createQuiz(mode = "RANDOM", selected = 1)
        val (a, b) = List(2) { add("Numeric", numeric) }
        val tutor = userInCourse(course, UserRoleInCourse.TUTOR)
        log(listOf(a to true, a to true), tutor).failsWith("more than once")
        log(listOf(a to true, b to true), tutor).failsWith("More questions")
        log(listOf(UUID.randomUUID() to true), tutor).failsWith("not found in quiz")
        log(listOf(a to true), userInCourse(UUID.randomUUID())).failsWith("no access to course")
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        assertThat(jdbc.queryForObject("select count(*) from quiz.question_result", Int::class.java)).isZero()
    }

    @Test
    fun `students cannot judge themselves unless the server does not and the administrator agrees`() {
        createQuiz()
        val question = add("Numeric", numeric)
        log(listOf(question to true)).failsWith("switched off")
        settings.set(CLIENT_REPORTED_RESULTS.key, true, null)
        log(listOf(question to true)).failsWith("switched off")
        settings.set(CLIENT_REPORTED_RESULTS.key, false, null)
        settings.set(SERVER_SIDE_CORRECTION.key, false, course)
        log(listOf(question to true)).failsWith("switched off")
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        letClientsReport()
        log(listOf(question to true)).path("logQuizCompleted.success").entity(Boolean::class.java).isEqualTo(true)
    }

    @Test
    fun `a threshold above the number of questions means all of them`() {
        createQuiz(required = 5, mode = "RANDOM", selected = 7)
        val (a, b) = List(2) { add("Numeric", numeric) }
        questions(student)
        submit("""{questionId: "$a", number: 42.5}, {questionId: "$b", number: 42.5}""")
            .path("submitQuizAnswers.feedback.success").entity(Boolean::class.java).isEqualTo(true)
            .path("submitQuizAnswers.feedback.correctness").entity(Double::class.java).isEqualTo(1.0)
        questions(student)
        submit("""{questionId: "$a", number: 42.5}""").path("submitQuizAnswers.feedback.success").entity(Boolean::class.java).isEqualTo(false)
    }

    private fun drawn(user: LoggedInUser = student) = questions(user).map { UUID.fromString(it["itemId"] as String) }

    private fun answers(ids: Collection<UUID>) = ids.joinToString { """{questionId: "$it", number: 42.5}""" }

    @Test
    fun `other modules get the solution only of a question the student is working on`() {
        createQuiz()
        val question = add("Cloze", cloze)
        val found = quizApi.questionWithSolution(question, student)
        assertThat(found.courseId).isEqualTo(course)
        assertThat((found.question as ClozeQuestion).clozeElements.toString()).contains("C right")
        assertThatThrownBy { quizApi.questionWithSolution(UUID.randomUUID(), student) }.hasMessageContaining("not found")
        assertThatThrownBy { quizApi.questionWithSolution(question, userInCourse(UUID.randomUUID())) }.hasMessageContaining("no access to course")
        unlock(false)
        assertThatThrownBy { quizApi.questionWithSolution(question, student) }.hasMessage("This content is not open yet.")
        assertThat(quizApi.questionWithSolution(question, admin).question.itemId).isEqualTo(question)
    }

    @Test
    fun `a question that was not drawn stays hidden from other modules, and asking draws nothing`() {
        createQuiz(mode = "RANDOM", selected = 1)
        val pool = List(3) { add("Numeric", numeric) }
        pool.forEach { assertThatThrownBy { quizApi.questionWithSolution(it, student) }.hasMessageContaining("not selected for you") }
        assertThat(jdbc.queryForObject("select count(*) from quiz.question_selection", Int::class.java)).isZero()
        val round = drawn()
        assertThat(pool.filter { runCatching { quizApi.questionWithSolution(it, student) }.isSuccess }).isEqualTo(round)
        submit(answers(round))
        assertThatThrownBy { quizApi.questionWithSolution(round.single(), student) }.hasMessageContaining("not selected for you")
    }

    @Test
    fun `students keep the questions drawn for them until they submit, and only these count`() {
        createQuiz(required = 2, mode = "RANDOM", selected = 2)
        val pool = List(12) { add("Numeric", numeric) }
        submit(answers(pool.take(2))).failsWith("Load the questions", "QUESTIONS_NOT_LOADED")
        val round = drawn()
        assertThat(round).hasSize(2)
        repeat(3) { assertThat(drawn()).isEqualTo(round) }
        val classmate = userInCourse(course)
        assertThat(List(5) { drawn(userInCourse(course)) }.toSet()).describedAs("others get their own").hasSizeGreaterThan(1)
        drawn(classmate)

        val others = pool - round.toSet()
        submit(answers(others.take(2))).failsWith("not selected for you", "QUESTION_NOT_SELECTED")
        submit(answers(listOf(round[0], others[0]))).failsWith("not selected for you")
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        assertThat(drawn()).describedAs("a refused submission does not end the round").isEqualTo(round)

        submit(answers(round)).path("submitQuizAnswers.feedback.success").entity(Boolean::class.java).isEqualTo(true)
        submit(answers(round)).failsWith("Load the questions", "QUESTIONS_NOT_LOADED")
        assertThat(published.of<ContentProgressedEvent>()).hasSize(1)
        assertThat(jdbc.queryForObject("select count(*) from quiz.question_selection where user_id = ?", Int::class.java, classmate.id)).isEqualTo(1)
        assertThat(drawn()).hasSize(2)
    }

    @Test
    fun `the first simultaneous readers agree on the questions, and one round is submitted once`() {
        createQuiz(mode = "RANDOM", selected = 3)
        repeat(12) { add("Numeric", numeric) }
        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val rounds = List(6) { executor.submit(Callable { drawn() }) }.map { it.get() }
            assertThat(rounds.toSet()).hasSize(1)
            List(4) { executor.submit { submit(answers(rounds[0])).errors().satisfy { } } }.forEach { it.get() }
        }
        assertThat(published.of<ContentProgressedEvent>()).hasSize(1)
    }

    @Test
    fun `a round survives changes to the quiz`() {
        createQuiz(mode = "RANDOM", selected = 2)
        val pool = List(4) { add("Numeric", numeric) }
        val (kept, removed) = drawn()
        mutate("removeQuestion(number: ${pool.indexOf(removed) + 1}) { assessmentId }").path("mutateQuiz").hasValue()
        assertThat(drawn()).hasSize(2).contains(kept).doesNotContain(removed)
        mutate("setNumberOfRandomlySelectedQuestions(numberOfRandomlySelectedQuestions: 3) { assessmentId }").path("mutateQuiz").hasValue()
        submit(answers(listOf(kept))).path("submitQuizAnswers.feedback.correctness").entity(Double::class.java).isEqualTo(0.5)
        assertThat(drawn()).hasSize(3)
    }

    @Test
    fun `only course staff see the question pool`() {
        createQuiz()
        val ids = List(2) { add("Numeric", numeric) }
        val document = """{ findQuizzesByAssessmentIds(assessmentIds: ["$quizId"]) { questionPool { itemId } selectedQuestions { itemId } } }"""
        run(student, document).path("findQuizzesByAssessmentIds[0].questionPool").entityList(Any::class.java).hasSize(0)
            .path("findQuizzesByAssessmentIds[0].selectedQuestions[*].itemId").entityList(UUID::class.java).containsExactly(*ids.toTypedArray())
        run(userInCourse(course, UserRoleInCourse.TUTOR), document).path("findQuizzesByAssessmentIds[0].questionPool").entityList(Any::class.java).hasSize(2)
    }

    @Test
    fun `students neither see nor answer the questions of a locked quiz`() {
        listOf("ORDERED", "RANDOM").forEach { mode ->
            if (mode == "ORDERED") createQuiz() else mutate("setQuestionPoolingMode(questionPoolingMode: RANDOM) { assessmentId }")
            val question = add("Numeric", numeric)
            unlock(false)
            assertThat(questions(student)).isEmpty()
            submit(answers(listOf(question))).failsWith("This content is not open yet")
            assertThat(questions(userInCourse(course, UserRoleInCourse.TUTOR))).isNotEmpty()
            unlock(true)
        }
        letClientsReport()
        unlock(false)
        log(listOf(numbers().first() to true)).failsWith("This content is not open yet")
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        submit("", userInCourse(course, UserRoleInCourse.TUTOR)).path("submitQuizAnswers.feedback").hasValue()
    }

    private fun submit(answers: String, user: LoggedInUser = student) = run(
        user,
        """mutation { submitQuizAnswers(input: {quizId: "$quizId", answers: [$answers]}) {
            feedback { success correctness hintsUsed } questions { questionId correct solution { $ALL_FIELDS } } } }""",
    )

    @Test
    fun `the server corrects answers a student gives to what they received`() {
        createQuiz(required = 5)
        val ids = addAllTypes()

        @Suppress("UNCHECKED_CAST")
        val right = (questions(student)[0]["answers"] as List<Map<String, Any?>>).single { it["answerText"] == "MC right" }["answerId"]
        val response = submit(
            """{questionId: "${ids[0]}", selectedAnswerIds: ["$right"], usedHint: true}
               {questionId: "${ids[1]}", blanks: [{elementIndex: 1, answer: "C right"}]}
               {questionId: "${ids[2]}", associations: [{left: "L2", right: "R2"}, {left: "L1", right: "R1"}]}
               {questionId: "${ids[3]}", text: "e RIGHT"}
               {questionId: "${ids[4]}", number: 41}
               {questionId: "${ids[5]}", selfAssessedCorrect: true}""",
        )
        response.path("submitQuizAnswers.questions[*].correct").entityList(Boolean::class.java).containsExactly(true, true, true, true, false, true)
            .path("submitQuizAnswers.questions[*].questionId").entityList(UUID::class.java).containsExactly(*ids.toTypedArray())
            .path("submitQuizAnswers.questions[4].solution.correctAnswer").entity(Double::class.java).isEqualTo(42.5)
            .path("submitQuizAnswers.feedback.success").entity(Boolean::class.java).isEqualTo(true)
            .path("submitQuizAnswers.feedback.hintsUsed").entity(Int::class.java).isEqualTo(1)
        val event = published.of<ContentProgressedEvent>().single()
        assertThat(event.userId).isEqualTo(student.id)
        assertThat(event.correctness).isEqualTo(5.0 / 6)
        assertThat(event.responses.map { it.response }).containsExactly(1f, 1f, 1f, 1f, 0f, 1f)
        assertThat(jdbc.queryForObject("select count(*) from quiz.question_result where correct", Int::class.java)).isEqualTo(5)
    }

    @Test
    fun `missing answers are wrong and solutions can stay hidden`() {
        createQuiz()
        val (a) = List(2) { add("Numeric", numeric) }
        settings.set(SHOW_SOLUTIONS.key, false, course)
        submit("""{questionId: "$a", number: 42.5}""")
            .path("submitQuizAnswers.feedback.correctness").entity(Double::class.java).isEqualTo(0.5)
            .path("submitQuizAnswers.questions[0].correct").entity(Boolean::class.java).isEqualTo(true)
            .path("submitQuizAnswers.questions[0].solution").valueIsNull()
        submit("""{questionId: "$a"}""", userInCourse(UUID.randomUUID())).failsWith("no access to course")
    }

    @Test
    fun `deleting a quiz deletes its items and its content`() {
        createQuiz()
        val ids = List(2) { add("Numeric", numeric) }
        submit(answers(ids))
        run(admin, """mutation { deleteQuiz(assessmentId: "$quizId") }""").path("deleteQuiz").entity(UUID::class.java).isEqualTo(quizId)
        assertThat(published.of<ItemChangeEvent>().map { it.itemId }).containsExactlyInAnyOrderElementsOf(ids)
        assertThat(jdbc.queryForObject("select count(*) from quiz.question", Int::class.java)).isZero()
        verify(exactly = 1) { content.deleteContent(quizId) }
        events.publish(ContentChangeEvent(listOf(quizId), CrudOperation.DELETE))
        await().atMost(Duration.ofSeconds(10)).untilAsserted {
            assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
        }
        run(admin, """mutation { deleteQuiz(assessmentId: "$quizId") }""").failsWith("not found")
    }

    @Test
    fun `a quiz stays if its content cannot be deleted`() {
        createQuiz()
        add("Numeric", numeric)
        every { content.deleteContent(quizId) } throws IllegalStateException("no")
        run(admin, """mutation { deleteQuiz(assessmentId: "$quizId") }""").failsWith("Something went wrong")
        assertThat(numbers()).hasSize(1)
    }

    @Test
    fun `a quiz disappears with its content, however often the event arrives`() {
        createQuiz()
        add("Numeric", numeric)
        events.publish(ContentChangeEvent(listOf(quizId), CrudOperation.UPDATE))
        repeat(2) { events.publish(ContentChangeEvent(listOf(UUID.randomUUID(), quizId), CrudOperation.DELETE)) }
        await().atMost(Duration.ofSeconds(10)).untilAsserted {
            assertThat(jdbc.queryForObject("select count(*) from quiz.quiz", Int::class.java)).isZero()
            assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
        }
    }

    @Test
    fun `the data of a user is deleted, in one course or everywhere`() {
        val other = userInCourse(course)
        val elsewhere = UUID.randomUUID()
        for (courseId in listOf(course, elsewhere)) {
            val (quiz, question) = UUID.randomUUID() to UUID.randomUUID()
            jdbc.update("insert into quiz.quiz values (?, ?, 1, 'RANDOM', 1)", quiz, courseId)
            jdbc.update("insert into quiz.question values (?, ?, 1, '{}')", question, quiz)
            for (user in listOf(student, other)) {
                jdbc.update("insert into quiz.question_result values (gen_random_uuid(), ?, ?, true, false, now())", question, user.id)
                jdbc.update("insert into quiz.question_selection values (?, ?, array[?])", quiz, user.id, question)
                jdbc.update("insert into quiz.rounds_of_day (quiz_id, user_id) values (?, ?)", quiz, user.id)
            }
        }
        fun rows(user: LoggedInUser) = listOf("question_result", "question_selection", "rounds_of_day")
            .map { jdbc.queryForObject("select count(*) from quiz.$it where user_id = ?", Int::class.java, user.id) }
        fun delete(courseId: UUID?) {
            events.publish(UserDataDeletionEvent(student.id, courseId))
            await().atMost(Duration.ofSeconds(10)).untilAsserted {
                assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
            }
        }

        every { courses.membershipsOfUser(student.id) } returns listOf(mockk { every { courseId } returns this@QuizTest.course })
        delete(course) // is a member again
        assertThat(rows(student)).containsExactly(2, 2, 2)
        delete(elsewhere)
        assertThat(rows(student)).containsExactly(1, 1, 1)
        repeat(2) { delete(null) }
        assertThat(rows(student)).containsExactly(0, 0, 0)
        assertThat(rows(other)).containsExactly(2, 2, 2)
    }

    @Test
    fun `a script cannot fill the database with rounds`() {
        createQuiz()
        val question = add("Numeric", numeric)
        fun stored() = jdbc.queryForObject("select count(*) from quiz.question_result", Int::class.java)
        repeat(21) { submit(answers(listOf(question))).errors().verify() }
        assertThat(stored()).isEqualTo(20)
        jdbc.update("update quiz.rounds_of_day set rounds = 99")
        submit("").errors().verify()
        val progressed = published.of<ContentProgressedEvent>().size
        submit("").failsWith("100 times today", "LIMIT_REACHED")
        settings.set(SUBMISSIONS_PER_DAY.key, 50, null)
        submit("").failsWith("50 times today", "LIMIT_REACHED")
        submit(answers(listOf(question)), userInCourse(course)).errors().verify()
        assertThat(published.of<ContentProgressedEvent>()).hasSize(progressed + 1)
        jdbc.update("update quiz.rounds_of_day set day = day - 1")
        submit(answers(listOf(question))).errors().verify()
    }
}
