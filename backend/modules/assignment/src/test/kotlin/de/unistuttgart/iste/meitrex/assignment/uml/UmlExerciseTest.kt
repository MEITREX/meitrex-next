package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.AssignmentModuleTest
import de.unistuttgart.iste.meitrex.assignment.COURSE_AI
import de.unistuttgart.iste.meitrex.assignment.UML_AUTO_EVALUATION
import de.unistuttgart.iste.meitrex.assignment.UML_AUTO_POINTS_PROVISIONAL
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.ai.AiTask
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.generated.dto.UmlAssessment
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class UmlExerciseTest(
    @Autowired val exercises: UmlExerciseRepository,
    @Autowired val solutions: UmlSolutionRepository,
    @Autowired val worker: UmlEvaluationWorker,
    @Autowired val queue: UmlEvaluationQueue,
    @Autowired val submissions: UmlSubmissionRepository,
    @Autowired val grading: UmlGradingService,
    @Autowired val transaction: TransactionTemplate,
    @Autowired val events: DomainEvents,
    @Autowired val jdbc: JdbcTemplate,
) : AssignmentModuleTest() {
    private val other = userInCourse(courseId)

    private fun exercise(showSolution: Boolean = false) = exercises.save(
        UmlExerciseEntity(assessmentId, courseId, "Model a library", showSolution, 10, 0.5, "SECRET RULES", UmlDiagramCode("reference code", "reference model")),
    )

    private fun repeatable(interval: Int?) {
        every { contents.contentsByIds(listOf(assessmentId)) } returns listOf(
            mockk<UmlAssessment> {
                every { assessmentMetadata.initialLearningInterval } returns interval
                every { metadata.name } returns "Library"
            },
        )
    }

    private fun mutate(user: LoggedInUser, field: String) = run(user, """mutation { mutateUmlExercise(assessmentId: "$assessmentId") { result: $field } }""")

    private fun save(
        user: LoggedInUser = student, submit: Boolean = true, model: String = "student model", studentId: UUID = user.id, solutionId: UUID? = null, code: String = "code",
    ) = mutate(user, """saveStudentSolution(studentId: "$studentId", diagram: {diagramCode: "$code", semanticModel: "$model"}, submit: $submit
            ${solutionId?.let { ", solutionId: \"$it\"" }.orEmpty()}) { id submittedAt evaluationStatus feedback { points } }""")

    private fun evaluateAgain(user: LoggedInUser) = mutate(user, """evaluateLatestSolution(studentId: "${student.id}") { evaluationStatus }""")

    private fun grade(user: LoggedInUser, solutionId: String?, points: Int, comment: String = "ok") =
        mutate(user, """gradeSolution(solutionId: "$solutionId", points: $points, comment: "$comment") { feedback { points comment gradedByTutor } evaluationStatus }""")

    private fun latest(user: LoggedInUser = student) = run(user, """{ getUmlExerciseByAssessmentId(assessmentId: "$assessmentId") {
        latestSolution(studentId: "${student.id}") { id evaluationStatus feedback { points comment gradedByTutor } } } }""")

    private fun answer(vararg deductions: Any, feedback: String = "Well done.\\n\\nCheck <script>x</script>") =
        """{"correct": [], "mistakes": [${deductions.joinToString { """{"kind": "WRONG", "description": "d", "deduction": $it}""" }}], "feedback": "$feedback"}"""

    /** As if everything had been submitted [days] ago. */
    private fun wait(days: Int) = jdbc.update("update assignment.uml_solution set submitted_at = submitted_at - ? * interval '1 day'", days)

    private fun openJobs() = jdbc.queryForObject("select count(*) from assignment.uml_evaluation_job where status in ('ENQUEUED', 'PROCESSING')", Int::class.java)

    private fun dueNow() = jdbc.update("update assignment.uml_evaluation_job set due_at = now() - interval '1 s'")

    @Test
    fun `creates assessment and exercise together`() {
        createdUmlAssessment()
        val mutation = """mutation { createUMLAssessment(${assessmentInput("UML_EXERCISE")}, createUmlExerciseInput:
            {description: "Model a library", totalPoints: 10, courseId: "${UUID.randomUUID()}", gradingRules: "SECRET"}) { id } }"""
        run(tutor, mutation).failsWith("NoAccessToCourseException")
        run(admin, mutation).path("createUMLAssessment.id").entity(UUID::class.java).isEqualTo(assessmentId)
        // the course is that of the chapter, whatever the input says
        assertThat(exercises.findByAssessmentId(assessmentId)!!.courseId).isEqualTo(courseId)
        assertThat(published.of<AssessmentContentMutatedEvent>().single().taskInformationList.single().publicText).isEqualTo("Model a library")
        val notification = published.of<NotificationEvent>().single()
        assertThat(notification.title).isEqualTo("New UML exercise: Sheet 1")
        assertThat(notification.link).isEqualTo("/courses/$courseId/uml/$assessmentId")
        assertThat(notification.courseId to notification.userIds).isEqualTo(courseId to emptyList<UUID>())
    }

    @Test
    fun `students see neither rules, nor the solution before it is due, nor what others do`() {
        exercise(showSolution = true)
        save(other)
        val query = """{ getUmlExerciseByAssessmentId(assessmentId: "$assessmentId") {
            description gradingRules tutorSolution { diagramCode } studentSubmissions { studentId solutions { id } } } }"""
        val before = run(student, query)
        before.path("getUmlExerciseByAssessmentId.gradingRules").valueIsNull()
        before.path("getUmlExerciseByAssessmentId.tutorSolution").valueIsNull()
        before.path("getUmlExerciseByAssessmentId.studentSubmissions").entityList(Any::class.java).hasSize(0)
        save(student)
        val after = run(student, query)
        assertThat(after.text("getUmlExerciseByAssessmentId.tutorSolution.diagramCode")).isEqualTo("reference code")
        after.path("getUmlExerciseByAssessmentId.studentSubmissions").entityList(Any::class.java).hasSize(1)
        val all = run(tutor, query)
        assertThat(all.text("getUmlExerciseByAssessmentId.gradingRules")).isEqualTo("SECRET RULES")
        all.path("getUmlExerciseByAssessmentId.studentSubmissions").entityList(Any::class.java).hasSize(2)
        run(stranger, query).failsWith("NoAccessToCourseException")
        latest(other).failsWith("NoAccessToCourseException")
    }

    @Test
    fun `only administrators change the exercise and only students their solutions`() {
        exercise()
        val update = """updateUmlExercise(input: {totalPoints: 20, gradingRules: "new"}) { totalPoints gradingRules }"""
        listOf(student, tutor).forEach { mutate(it, update).failsWith("NoAccessToCourseException") }
        assertThat(mutate(admin, update).text("mutateUmlExercise.result")).contains("20").contains("new")
        mutate(student, """updateTutorSolution(tutorSolution: {diagramCode: "x"}) { id }""").failsWith("NoAccessToCourseException")
        save(other, studentId = student.id).failsWith("NoAccessToCourseException")
        val foreign = save(student, submit = false).text("mutateUmlExercise.result.id")
        save(other, solutionId = UUID.fromString(foreign)).failsWith("MeitrexNotFoundException")
    }

    @Test
    fun `there is one draft, and a second attempt only if the exercise is repeatable`() {
        exercise()
        val create = { previous: Boolean -> mutate(student, """createUmlSolution(studentId: "${student.id}", createFromPrevious: $previous) { id submittedAt diagram { diagramCode } }""") }
        assertThat(create(false).text("mutateUmlExercise.result.diagram.diagramCode")).contains("class(\"Person\")")
        create(false).failsWith("InvalidInputException", "draft")
        save(submit = false)
        save()
        assertThat(solutions.count()).isEqualTo(1)

        repeatable(null)
        create(true).failsWith("InvalidInputException", "not repeatable", "NOT_REPEATABLE")
        save().failsWith("InvalidInputException", "not repeatable")
        repeatable(7)
        wait(6)
        create(true).failsWith("InvalidInputException", "7 day(s)")
        save().failsWith("InvalidInputException", "7 day(s)")
        wait(1)
        assertThat(create(true).text("mutateUmlExercise.result.diagram.diagramCode")).isEqualTo("code")
        val order = run(student, """{ getUmlExerciseByAssessmentId(assessmentId: "$assessmentId") {
            solutionsByStudent(studentId: "${student.id}") { submittedAt } latestSolution(studentId: "${student.id}") { submittedAt } } }""")
        order.path("getUmlExerciseByAssessmentId.solutionsByStudent[0].submittedAt").hasValue()
        order.path("getUmlExerciseByAssessmentId.latestSolution.submittedAt").valueIsNull()
    }

    @Test
    fun `a submitted solution is evaluated once, and the points are worked out here`() {
        exercise()
        val task = mutableListOf<AiTask>()
        every { ai.complete(capture(task)) } returns answer(2, 1.5)
        assertThat(save().text("mutateUmlExercise.result.evaluationStatus")).isEqualTo("ENQUEUED")
        assertThat(worker.runNext()).isTrue()
        assertThat(worker.runNext()).isFalse()

        assertThat(task.single().userPrompt).contains("## Diagram code\ncode", "student model", "reference code", "reference model", "SECRET RULES", "Model a library")
        assertThat(task.single().systemPrompt).doesNotContain("student model")
        assertThat(task.single().jsonSchema).isNotNull()
        val result = latest()
        assertThat(result.text("getUmlExerciseByAssessmentId.latestSolution.evaluationStatus")).isEqualTo("DONE")
        assertThat(result.text("getUmlExerciseByAssessmentId.latestSolution.feedback.points")).isEqualTo("7")
        assertThat(result.text("getUmlExerciseByAssessmentId.latestSolution.feedback.gradedByTutor")).isEqualTo("false")
        assertThat(result.text("getUmlExerciseByAssessmentId.latestSolution.feedback.comment"))
            .isEqualTo("<p>Well done.</p><p>Check &lt;script&gt;x&lt;/script&gt;</p>")
        val progress = published.of<ContentProgressedEvent>().single()
        assertThat(progress.userId to progress.correctness).isEqualTo(student.id to 0.7)
        assertThat(published.of<NotificationEvent>().single().userIds).containsExactly(student.id)
        assertThat(published.of<NotificationEvent>().single().title).isEqualTo("Graded: Library")
        evaluateAgain(student).failsWith("InvalidInputException", "already graded")
        evaluateAgain(other).failsWith("NoAccessToCourseException")
    }

    @Test
    fun `points never leave the range of the exercise`() {
        exercise()
        every { ai.complete(any()) } returns answer(1000, 5)
        save()
        worker.runNext()
        assertThat(latest().text("getUmlExerciseByAssessmentId.latestSolution.feedback.points")).isEqualTo("0")
    }

    @Test
    fun `unusable answers are repeated and then reported as failed`() {
        exercise()
        every { ai.complete(any()) } returnsMany listOf(answer(-5), "no json", null)
        save()
        repeat(3) {
            assertThat(worker.runNext()).isTrue()
            assertThat(worker.runNext()).isFalse() // waits before the next attempt
            dueNow()
        }
        assertThat(worker.runNext()).isFalse()
        val failed = latest()
        assertThat(failed.text("getUmlExerciseByAssessmentId.latestSolution.evaluationStatus")).isEqualTo("FAILED")
        failed.path("getUmlExerciseByAssessmentId.latestSolution.feedback").valueIsNull()
        assertThat(published.of<NotificationEvent>().single().title).contains("failed")
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        assertThat(evaluateAgain(student).text("mutateUmlExercise.result.evaluationStatus")).isEqualTo("ENQUEUED")
    }

    @Test
    fun `without AI a tutor grades`() {
        exercise()
        every { ai.enabled } returns false
        val saved = save()
        saved.path("mutateUmlExercise.result.evaluationStatus").valueIsNull()
        assertThat(worker.runNext()).isFalse()
        evaluateAgain(tutor).failsWith("FeatureDisabledException")

        val id = saved.text("mutateUmlExercise.result.id")
        grade(student, id, 10).failsWith("NoAccessToCourseException")
        grade(tutor, id, 11).failsWith("InvalidInputException", "between 0 and 10")
        assertThat(grade(tutor, id, 8).text("mutateUmlExercise.result.feedback")).contains("points=8").contains("gradedByTutor=true")
        assertThat(published.of<ContentProgressedEvent>().single().success).isTrue()
        verify(exactly = 0) { ai.complete(any()) }
    }

    @Test
    fun `students work on an exercise only when its stage is open`() {
        exercise()
        val draft = save(submit = false).text("mutateUmlExercise.result.id")
        every { contents.isAvailableToBeWorkedOn(assessmentId, student.id) } returns false
        val create = { user: LoggedInUser -> mutate(user, """createUmlSolution(studentId: "${user.id}", createFromPrevious: false) { id }""") }
        create(student).failsWith("InvalidInputException", "not open yet")
        save(submit = false).failsWith("InvalidInputException", "not open yet")
        save(solutionId = UUID.fromString(draft)).failsWith("InvalidInputException", "not open yet")
        assertThat(solutions.findAll().single().submittedAt).isNull()

        every { contents.isAvailableToBeWorkedOn(assessmentId, tutor.id) } returns false
        create(tutor).errors().verify()
    }

    @Test
    fun `students cannot read the task of a locked exercise until they have handed something in`() {
        exercise()
        val query = """{ getUmlExerciseByAssessmentId(assessmentId: "$assessmentId") { description totalPoints requiredPercentage } }"""
        every { contents.isAvailableToBeWorkedOn(assessmentId, any()) } returns false
        val hidden = run(student, query)
        assertThat(hidden.text("getUmlExerciseByAssessmentId")).contains("description=,", "totalPoints=0", "requiredPercentage=null")
        assertThat(run(tutor, query).text("getUmlExerciseByAssessmentId")).contains("Model a library", "totalPoints=10")

        every { contents.isAvailableToBeWorkedOn(assessmentId, any()) } returns true
        save()
        every { contents.isAvailableToBeWorkedOn(assessmentId, any()) } returns false
        assertThat(run(student, query).text("getUmlExerciseByAssessmentId")).contains("Model a library", "totalPoints=10")
    }

    @Test
    fun `the task keeps simple formatting only`() {
        createdUmlAssessment()
        val attack = "<p style='position:fixed'>Model</p><style>*{display:none}</style><img src='https://example.org/x'><form><b>it</b></form>"
        run(admin, """mutation { createUMLAssessment(${assessmentInput("UML_EXERCISE")}, createUmlExerciseInput:
            {description: "$attack", totalPoints: 10, courseId: "$courseId"}) { id } }""").errors().verify()
        assertThat(exercises.findByAssessmentId(assessmentId)!!.description).isEqualTo("<p>Model</p><b>it</b>")
        assertThat(mutate(admin, """updateUmlExercise(input: {description: "$attack!"}) { description }""").text("mutateUmlExercise.result.description"))
            .isEqualTo("<p>Model</p><b>it</b>!")
    }

    private val feedbackFields = "id points comment gradedByTutor provisional withheldComment withheldReason"

    private fun feedback(user: LoggedInUser) = run(user, """{ getUmlExerciseByAssessmentId(assessmentId: "$assessmentId") {
        latestSolution(studentId: "${student.id}") { id feedback { $feedbackFields } } } }""")
        .path("getUmlExerciseByAssessmentId.latestSolution.feedback").entity(Map::class.java).get()

    private fun confirm(user: LoggedInUser, solutionId: Any?, feedbackId: Any?) =
        mutate(user, """confirmEvaluation(solutionId: "$solutionId", feedbackId: "$feedbackId") { feedback { $feedbackFields } }""")

    @Test
    fun `feedback that gives the reference solution away reaches only tutors`() {
        exercises.save(UmlExerciseEntity(assessmentId, courseId, "Model a library", false, 10, 0.5, null, UmlDiagramCode("class(\"LoanPeriod\")")))
        every { ai.complete(any()) } returns answer(4, feedback = "Good. Add a <loan period>.")
        save()
        worker.runNext()
        val seen = feedback(student)
        assertThat(seen["points"]).isEqualTo(6)
        assertThat(seen["comment"].toString()).contains("no written feedback").doesNotContainIgnoringCase("loan")
        assertThat(seen["withheldComment"]).isNull()
        assertThat(seen["withheldReason"]).isNull()
        val staff = feedback(tutor)
        assertThat(staff["withheldComment"]).isEqualTo("<p>Good. Add a &lt;loan period&gt;.</p>")
        assertThat(staff["withheldReason"].toString()).contains("LoanPeriod")
        assertThat(published.of<ContentProgressedEvent>().single().success).isTrue()
    }

    @Test
    fun `an empty diagram gets no points and never reaches the model with the reference solution`() {
        exercise()
        save(code = " ")
        assertThat(worker.runNext()).isTrue()
        assertThat(feedback(student)["points"]).isEqualTo(0)
        verify(exactly = 0) { ai.complete(any()) }
    }

    @Test
    fun `provisional points count when a tutor confirms them`() {
        exercise()
        settings.set(UML_AUTO_POINTS_PROVISIONAL.key, true, courseId)
        every { ai.complete(any()) } returns answer(2)
        val id = save().text("mutateUmlExercise.result.id")
        worker.runNext()
        val seen = feedback(student)
        assertThat(listOf(seen["points"], seen["provisional"], seen["gradedByTutor"])).containsExactly(8, true, false)
        mutate(admin, "updateUmlExercise(input: {requiredPercentage: 0.6}) { id }").errors().verify()
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()

        confirm(student, id, seen["id"]).failsWith("NoAccessToCourseException")
        confirm(tutor, id, UUID.randomUUID()).failsWith("InvalidInputException", "newer evaluation")
        confirm(tutor, id, seen["id"]).errors().verify()
        val confirmed = feedback(student)
        assertThat(listOf(confirmed["points"], confirmed["provisional"], confirmed["gradedByTutor"])).containsExactly(8, false, true)
        assertThat(confirmed["comment"]).isEqualTo(seen["comment"])
        assertThat(published.of<ContentProgressedEvent>().map { it.userId to it.correctness }).containsExactly(student.id to 0.8)
        assertThat(published.of<NotificationEvent>().map { it.title }).containsExactly("Provisional points: Library", "Points confirmed: Library")
        confirm(tutor, id, confirmed["id"]).failsWith("InvalidInputException", "already graded")
    }

    @Test
    fun `students hear of points, other points and other feedback, with a link to the attempt`() {
        exercise()
        val id = save().text("mutateUmlExercise.result.id")
        fun titles() = published.of<NotificationEvent>().map { it.title }.toList()
        grade(tutor, id, 7).errors().verify()
        grade(tutor, id, 7).errors().verify()
        assertThat(titles()).containsExactly("Graded: Library")
        grade(tutor, id, 8, "better").errors().verify()
        grade(tutor, id, 8, "even better").errors().verify()
        assertThat(titles().drop(1)).containsExactly("Points changed: Library", "New feedback: Library")
        for (notification in published.of<NotificationEvent>()) {
            assertThat(notification.link).isEqualTo("/courses/$courseId/uml/$assessmentId?attempt=$id")
            assertThat(notification.userIds).containsExactly(student.id)
            assertThat(notification.mergeKey.toString()).isEqualTo(id)
            assertThat(notification.message).isEmpty()
        }
    }

    @Test
    fun `confirming points that count already is no new progress`() {
        exercise()
        every { ai.complete(any()) } returns answer(2)
        val id = save().text("mutateUmlExercise.result.id")
        worker.runNext()
        confirm(tutor, id, feedback(tutor)["id"]).errors().verify()
        assertThat(feedback(tutor)["gradedByTutor"]).isEqualTo(true)
        assertThat(published.of<ContentProgressedEvent>()).hasSize(1)
        assertThat(published.of<NotificationEvent>().map { it.title }).containsExactly("Graded: Library", "Points confirmed: Library")
    }

    @Test
    fun `comments of tutors keep simple formatting only`() {
        exercise()
        val id = save().text("mutateUmlExercise.result.id")
        val comment = "<p onclick='x()'>Good <b>work</b><script>x()</script></p><a href='javascript:x()'>a</a><img src=x onerror=x()>"
        grade(tutor, id, 8, comment).path("mutateUmlExercise.result.feedback.comment").entity(String::class.java)
            .isEqualTo("<p>Good <b>work</b></p><a rel=\"noopener noreferrer nofollow\">a</a>")
    }

    @Test
    fun `a course can leave grading to tutors`() {
        exercise()
        settings.set(UML_AUTO_EVALUATION.key, false, courseId)
        save().path("mutateUmlExercise.result.evaluationStatus").valueIsNull()
        evaluateAgain(student).failsWith("FeatureDisabledException")
        assertThat(evaluateAgain(tutor).text("mutateUmlExercise.result.evaluationStatus")).isEqualTo("ENQUEUED")
    }

    @Test
    fun `an evaluation does not overwrite the tutor who graded meanwhile`() {
        exercise()
        val id = save().text("mutateUmlExercise.result.id")
        every { ai.complete(any()) } answers {
            grade(tutor, id, 9).errors().verify()
            answer(10)
        }
        worker.runNext()
        val result = latest()
        assertThat(result.text("getUmlExerciseByAssessmentId.latestSolution.feedback.points")).isEqualTo("9")
        assertThat(result.text("getUmlExerciseByAssessmentId.latestSolution.evaluationStatus")).isEqualTo("DONE")
        assertThat(published.of<ContentProgressedEvent>()).hasSize(1)
    }

    @Test
    fun `a new attempt replaces the evaluation of the one before`() {
        exercise()
        repeatable(1)
        val first = save().text("mutateUmlExercise.result.id")
        every { ai.complete(any()) } answers {
            // handed in while the model still thinks about the first one
            wait(1)
            save().errors().verify()
            assertThat(openJobs()).isEqualTo(1)
            answer(10)
        } andThen answer(1)
        worker.runNext()
        assertThat(solutions.findAll().map { it.feedback }).containsOnlyNulls()
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        worker.runNext()
        assertThat(latest().text("getUmlExerciseByAssessmentId.latestSolution.feedback.points")).isEqualTo("9")

        // feedback on the first attempt is shown, but says nothing about where the student stands now
        grade(tutor, first, 2).errors().verify()
        assertThat(published.of<ContentProgressedEvent>().map { it.correctness }).containsExactly(0.9)
    }

    @Test
    fun `tutors see where the model differs from the diagram`() {
        exercise()
        every { ai.complete(any()) } returns answer(1).replace("\"feedback\"", "\"modelDifferences\": \"Invoice is missing\", \"feedback\"")
        save(model = "Invoice")
        worker.runNext()
        val query = """{ getUmlExerciseByAssessmentId(assessmentId: "$assessmentId") { latestSolution(studentId: "${student.id}") { feedback { modelDifferences } } } }"""
        val path = "getUmlExerciseByAssessmentId.latestSolution.feedback.modelDifferences"
        assertThat(run(tutor, query).text(path)).contains("does not: Invoice.").contains("Invoice is missing")
        run(student, query).path(path).valueIsNull()
    }

    @Test
    fun `changing the points of the exercise reports progress again`() {
        exercise()
        grade(tutor, save().text("mutateUmlExercise.result.id"), 8).errors().verify()
        repeat(2) { mutate(admin, "updateUmlExercise(input: {totalPoints: 20}) { totalPoints }").errors().verify() }
        assertThat(published.of<ContentProgressedEvent>().map { it.success to it.correctness }).containsExactly(true to 0.8, false to 0.4)
    }

    @Test
    fun `a new evaluation cannot replace what a tutor has graded`() {
        exercise()
        val id = UUID.fromString(save().text("mutateUmlExercise.result.id"))
        grade(tutor, id.toString(), 9).errors().verify()
        evaluateAgain(tutor).failsWith("InvalidInputException", "tutor has already graded")
        assertThat(openJobs()).isZero()
        transaction.executeWithoutResult { grading.applyEvaluation(id, UmlEvaluation(1, "x", null)) }
        assertThat(solutions.findAll().single().feedback!!.points).isEqualTo(9)
    }

    @Test
    fun `asking for an evaluation waits for a tutor who is just grading`() {
        exercise()
        settings.set(UML_AUTO_EVALUATION.key, false, courseId)
        val id = UUID.fromString(save().text("mutateUmlExercise.result.id"))
        settings.set(UML_AUTO_EVALUATION.key, true, courseId)
        val pool = Executors.newSingleThreadExecutor()
        val again = transaction.execute {
            submissions.lockBySolution(id)
            val asked = pool.submit<GraphQlTester.Response> { evaluateAgain(student) }
            assertThatThrownBy { asked.get(1, TimeUnit.SECONDS) }.isInstanceOf(TimeoutException::class.java)
            grading.applyTutorGrading(solutions.getReferenceById(id), 9, "ok", tutor.id)
            asked
        }!!
        again.get(30, TimeUnit.SECONDS).failsWith("InvalidInputException", "already graded")
        pool.shutdown()
        assertThat(openJobs()).isZero()
    }

    @Test
    fun `a course without AI leaves solutions to tutors and reports no failure`() {
        exercise()
        save(other)
        settings.set(COURSE_AI.key, false, courseId)
        save().path("mutateUmlExercise.result.evaluationStatus").valueIsNull()
        evaluateAgain(tutor).failsWith("FeatureDisabledException")
        assertThat(openJobs()).isEqualTo(1)

        // submitted before AI was switched off
        worker.runNext()
        assertThat(openJobs()).isZero()
        assertThat(published.of<NotificationEvent>()).isEmpty()
        verify(exactly = 0) { ai.complete(any()) }
    }

    @Test
    fun `a slow evaluation keeps its claim, however long it takes`() {
        exercise()
        every { ai.complete(any()) } answers {
            dueNow() // the lease is over
            worker.poll()
            assertThat(queue.claim()).isNull()
            answer(1)
        }
        save()
        worker.runNext()
        assertThat(latest().text("getUmlExerciseByAssessmentId.latestSolution.feedback.points")).isEqualTo("9")
        verify(exactly = 1) { ai.complete(any()) }
    }

    @Test
    fun `an evaluation that is lost again and again fails in the end`() {
        exercise()
        save()
        repeat(3) {
            assertThat(queue.claim()).isNotNull()
            dueNow()
        }
        assertThat(queue.claim()).isNull()
        repeat(2) { assertThat(worker.runNext()).isFalse() }
        assertThat(latest().text("getUmlExerciseByAssessmentId.latestSolution.evaluationStatus")).isEqualTo("FAILED")
        assertThat(published.of<NotificationEvent>().single().title).contains("failed")
    }

    @Test
    fun `replicas share the work and never do it twice`() {
        exercise()
        repeat(20) { save(userInCourse(courseId)) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(4)
        val claims = (1..4).map { pool.submit<List<UUID>> { start.await(); generateSequence { queue.claim()?.solutionId }.toList() } }
        start.countDown()
        val claimed = claims.flatMap { it.get(30, TimeUnit.SECONDS) }
        pool.shutdown()
        // skip locked lets a replica see nothing while others hold the last rows, so some may be left for the next poll
        val rest = generateSequence { queue.claim()?.solutionId }.toList()
        assertThat(claimed + rest).hasSize(20).doesNotHaveDuplicates()
    }

    @Test
    fun `work of a lost replica is taken over and its late result dropped`() {
        exercise()
        save()
        val lost = queue.claim()!!
        assertThat(queue.claim()).isNull()
        dueNow()
        val next = queue.claim()!!
        assertThat(next.solutionId).isEqualTo(lost.solutionId)
        assertThat(queue.finish(lost)).isFalse()
        assertThat(queue.finish(next)).isTrue()
    }

    @Test
    fun `the poll evaluates in the background`() {
        exercise()
        every { ai.complete(any()) } returns answer(1)
        repeat(3) { save(userInCourse(courseId)) }
        await().untilAsserted {
            worker.poll()
            assertThat(solutions.findAll().map { it.feedback?.points }).containsExactly(9, 9, 9)
        }
        verify(exactly = 3) { ai.complete(any()) }
    }

    @Test
    fun `deleting the content deletes all solutions`() {
        exercise()
        save()
        events.publish(ContentChangeEvent(listOf(assessmentId), CrudOperation.DELETE))
        await().untilAsserted {
            assertThat(exercises.count()).isZero()
            assertThat(solutions.count()).isZero()
        }
    }

    private fun delete(user: UUID, course: UUID?) {
        events.publish(UserDataDeletionEvent(user, course))
        await().untilAsserted { assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero() }
    }

    @Test
    fun `the solutions of a user are deleted, those graded by the user stay without the name`() {
        exercise()
        val own = save().text("mutateUmlExercise.result.id")
        val others = save(other).text("mutateUmlExercise.result.id")
        listOf(own, others).forEach { grade(tutor, it, 5).errors().verify() }
        fun students() = submissions.findAll().map { it.studentId }
        fun graders() = solutions.findAll().map { it.feedback?.tutorId }

        every { courses.membershipsOfUser(student.id) } returns listOf(mockk { every { courseId } returns this@UmlExerciseTest.courseId })
        delete(student.id, courseId) // is a member again
        every { courses.membershipsOfUser(any()) } returns emptyList()
        delete(student.id, UUID.randomUUID())
        delete(tutor.id, UUID.randomUUID())
        assertThat(students()).containsExactlyInAnyOrder(student.id, other.id)
        assertThat(graders()).containsOnly(tutor.id)

        delete(student.id, courseId)
        assertThat(students()).containsExactly(other.id)
        delete(tutor.id, courseId)
        assertThat(graders()).containsExactly(DELETED_USER)
        run(other, """{ getUmlExerciseByAssessmentId(assessmentId: "$assessmentId") { latestSolution(studentId: "${other.id}") { feedback { points gradedByTutor } } } }""")
            .path("getUmlExerciseByAssessmentId.latestSolution.feedback.gradedByTutor").entity(Boolean::class.java).isEqualTo(true)
        repeat(2) { delete(other.id, null) }
        assertThat(solutions.count() + submissions.count()).isZero()
    }

    @Test
    fun `an evaluation that is running brings nothing back`() {
        exercise()
        save()
        every { ai.complete(any()) } answers {
            delete(student.id, null)
            answer(1)
        }
        published.all.clear()
        assertThat(worker.runNext()).isTrue()
        assertThat(solutions.count() + submissions.count()).isZero()
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        assertThat(published.of<NotificationEvent>()).isEmpty()
        assertThat(worker.runNext()).isFalse()
    }
}
