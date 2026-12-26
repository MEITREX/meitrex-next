package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.assignment.AssignmentModuleTest
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.assignment.AssignmentApi
import de.unistuttgart.iste.meitrex.contracts.assignment.CodeGrading
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationsWithdrawnEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentType
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.springframework.jdbc.core.JdbcTemplate

class AssignmentTest(
    @Autowired val assignmentApi: AssignmentApi,
    @Autowired val gradings: AssignmentGradingRepository,
    @Autowired val events: DomainEvents,
    @Autowired val jdbc: JdbcTemplate,
) : AssignmentModuleTest() {
    private val exerciseId = UUID.randomUUID()

    private fun save(vararg gradings: String, by: LoggedInUser = tutor) = run(by, """mutation {
        saveGradings(assessmentId: "$assessmentId", gradings: [${gradings.joinToString()}]) {
            studentId achievedCredits date exerciseGradings { achievedCredits subexerciseGradings { achievedCredits } } } }""")

    private fun credits(studentId: UUID, vararg items: Pair<UUID, Double?>) =
        """{studentId: "$studentId", items: [${items.joinToString { (id, credits) -> """{itemId: "$id", achievedCredits: $credits}""" }}]}"""

    private fun total(studentId: UUID, credits: Double?) = """{studentId: "$studentId", achievedCredits: $credits}"""

    /** What a tutor grades: 1a with 3 credits, 1b with 2 and 2 with 5. */
    private fun AssignmentEntity.cells() = gradedItems.keys.toList()

    private fun stored(user: LoggedInUser = tutor) = run(user, """{ getGradingsForAssignment(assessmentId: "$assessmentId") {
        studentId achievedCredits exerciseGradings { achievedCredits subexerciseGradings { achievedCredits } } } }""")

    private fun GraphQlTester.Response.numbers(path: String) = path(path).entityList(Double::class.javaObjectType).get()

    private fun correctness(studentId: UUID = student.id) = published.of<ContentProgressedEvent>().filter { it.userId == studentId }.map { it.correctness }

    private fun create(total: Double, subexerciseCredits: Double = 4.0) = """mutation {
        createAssignmentAssessment(${assessmentInput("ASSIGNMENT")}, assignmentInput: {
            assignmentType: EXERCISE_SHEET, totalCredits: $total, description: "<p>Graphs</p>",
            exercises: [{itemId: "$exerciseId", totalExerciseCredits: 4, number: "1", subexercises: [
                {itemId: "${UUID.randomUUID()}", parentExerciseId: "$exerciseId", totalSubexerciseCredits: $subexerciseCredits, number: "a"}
            ]}]
        }) { id assignment { totalCredits exercises { number subexercises { number totalSubexerciseCredits } } } }
    }"""

    @Test
    fun `creates assessment and assignment together`() {
        createdAssignment()
        val response = run(admin, create(4.0))
        assertThat(response.text("createAssignmentAssessment.assignment.totalCredits")).isEqualTo("4.0")
        assertThat(response.text("createAssignmentAssessment.assignment.exercises[0].subexercises[0].number")).isEqualTo("a")
        assertThat(published.of<AssessmentContentMutatedEvent>().single().taskInformationList.single().publicText).contains("Description: Graphs")
        assertThat(published.of<NotificationEvent>().single().link).isEqualTo("/courses/$courseId/assignment/$assessmentId")
        assertThat(published.of<NotificationEvent>().single().title).isEqualTo("New exercise sheet: Sheet 1")
    }

    @Test
    fun `refuses sums that do not add up, users who are no administrators and other content types`() {
        createdAssignment()
        run(admin, create(5.0)).failsWith("InvalidInputException", "add up")
        run(admin, create(4.0, subexerciseCredits = 3.0)).failsWith("InvalidInputException", "add up")
        run(tutor, create(4.0)).failsWith("NoAccessToCourseException")
        run(stranger, create(4.0)).failsWith("NoAccessToCourseException")
        run(admin, create(4.0).replace("type: ASSIGNMENT", "type: QUIZ")).failsWith("InvalidInputException", "content type")
        assertThat(assignments.count()).isZero()
        assertThat(published.all).isEmpty()
    }

    @Test
    fun `each exercise gets its own item with its skills`() {
        createdAssignment()
        val skills = { name: String -> """associatedBloomLevels: [APPLY], associatedSkills: [{skillName: "$name", skillCategory: "c", isCustomSkill: false}]""" }
        val document = create(4.0)
            .replace("skillTypes: [APPLY]}", "skillTypes: [APPLY]}, items: [{${skills("sheet")}}]")
            .replace("number: \"a\"", "number: \"a\", item: {${skills("part")}}")
            .replace(") { id assignment", ") { items { id } assignment").replace("exercises { number", "exercises { itemId number")
        val response = run(admin, document)
        assertThat(added.map { it.second.associatedSkills.single().skillName }).containsExactly("sheet", "part")
        assertThat(response.path("createAssignmentAssessment.items[*].id").entityList(UUID::class.java).get()).isEqualTo(added.map { it.first })
        response.path("createAssignmentAssessment.assignment.exercises[0].itemId").entity(UUID::class.java).isEqualTo(added[0].first)
        run(admin, document.replace("items: [{", "items: [{associatedSkills: [], associatedBloomLevels: []}, {associatedSkills: [], associatedBloomLevels: []}, {"))
            .failsWith("InvalidInputException", "more items")
    }

    @Test
    fun `a new exercise uses the item of the assessment it names, otherwise a new one`() {
        sheet()
        val existing = UUID.randomUUID()
        items(existing)
        val create = { id: UUID, item: String -> run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            createExercise(input: {itemId: "$id", totalExerciseCredits: 1, subexercises: [] $item}) { itemId } } }""") }
        val item = ", item: {associatedSkills: [], associatedBloomLevels: [APPLY]}"
        create(existing, item).path("mutateAssignment.createExercise.itemId").entity(UUID::class.java).isEqualTo(existing)
        verify { contents.updateItem(assessmentId, match { it.id == existing && it.associatedBloomLevels.size == 1 }) }
        assertThat(added).isEmpty()
        create(UUID.randomUUID(), "").path("mutateAssignment.createExercise.itemId").entity(UUID::class.java)
            .satisfies { assertThat(it).isEqualTo(added.single().first) }
    }

    @Test
    fun `an assignment without exercises answers its items as a whole`() {
        assignments.save(AssignmentEntity(assessmentId, courseId, AssignmentType.PHYSICAL_TEST, totalCredits = 10.0))
        members(student.id)
        val item = UUID.randomUUID()
        items(item)
        save(total(student.id, 6.0)).errors().verify()
        assertThat(published.of<ContentProgressedEvent>().single().responses).containsExactly(ContentProgressedEvent.Response(item, 0.6f))
    }

    @Test
    fun `an item id in use cannot be taken over`() {
        val sheet = sheet()
        items(sheet.exercises[0].itemId)
        run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            createExercise(input: {itemId: "${sheet.exercises[0].itemId}", totalExerciseCredits: 0, subexercises: []}) { itemId } } }""")
            .failsWith("ResourceAlreadyExistsException")
    }

    @Test
    fun `finds assignments in order and hides those of other courses`() {
        sheet()
        val query = """{ findAssignmentsByAssessmentIds(assessmentIds: ["${UUID.randomUUID()}", "$assessmentId"]) { assessmentId exercises { number } } }"""
        val found = run(student, query)
        found.path("findAssignmentsByAssessmentIds[0]").valueIsNull()
        assertThat(found.path("findAssignmentsByAssessmentIds[1].exercises[*].number").entityList(String::class.java).get()).containsExactly("1", "2")
        run(stranger, query).path("findAssignmentsByAssessmentIds[1]").valueIsNull()
    }

    @Test
    fun `changing exercises keeps all sums right and reports deleted items`() {
        val sheet = sheet()
        val (exercise, plain) = sheet.exercises
        val added = UUID.randomUUID()
        run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            createSubexercise(input: {itemId: "$added", parentExerciseId: "${exercise.itemId}", totalSubexerciseCredits: 4, number: "c"}) { itemId }
            updateSubexercise(input: {itemId: "${exercise.subexercises[0].itemId}", totalSubexerciseCredits: 1, number: "A"}) { number }
            deleteSubexercise(itemId: "${exercise.subexercises[1].itemId}")
            deleteExercise(itemId: "${plain.itemId}")
        } }""").errors().verify()
        val now = run(admin, """{ findAssignmentsByAssessmentIds(assessmentIds: ["$assessmentId"]) {
            totalCredits exercises { totalExerciseCredits subexercises { number } } } }""")
        assertThat(now.text("findAssignmentsByAssessmentIds[0].totalCredits")).isEqualTo("5.0")
        assertThat(now.text("findAssignmentsByAssessmentIds[0].exercises")).contains("totalExerciseCredits=5.0").contains("A").contains("c")
        assertThat(published.of<ItemChangeEvent>().map { it.itemId }).containsExactlyInAnyOrder(exercise.subexercises[1].itemId, plain.itemId)
    }

    @Test
    fun `updating an exercise replaces its parts`() {
        val exercise = sheet().exercises[0]
        val kept = exercise.subexercises[1].itemId
        val response = run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            updateExercise(input: {itemId: "${exercise.itemId}", totalExerciseCredits: 7, number: "1*", subexercises: [
                {itemId: "$kept", parentExerciseId: "${exercise.itemId}", totalSubexerciseCredits: 7}]}) { number subexercises { itemId } } } }""")
        assertThat(response.path("mutateAssignment.updateExercise.subexercises[*].itemId").entityList(UUID::class.java).get()).containsExactly(kept)
        assertThat(assignments.findById(assessmentId).get().totalCredits).isEqualTo(12.0)
        assertThat(published.of<ItemChangeEvent>().map { it.itemId }).containsExactly(exercise.subexercises[0].itemId)
        run(tutor, """mutation { mutateAssignment(assessmentId: "$assessmentId") { deleteExercise(itemId: "${exercise.itemId}") } }""")
            .failsWith("NoAccessToCourseException")
    }

    private fun log(credits: Double, first: Double, second: Double, studentId: UUID? = null, sheet: AssignmentEntity) = """mutation {
        logAssignmentCompleted(input: {assessmentId: "$assessmentId", achievedCredits: $credits, ${studentId?.let { "studentId: \"$it\"," }.orEmpty()}
            completedExercises: [
                {itemId: "${sheet.exercises[0].itemId}", achievedCredits: $first, completedSubexercises: [
                    {itemId: "${sheet.exercises[0].subexercises[0].itemId}", achievedCredits: $first}]},
                {itemId: "${sheet.exercises[1].itemId}", achievedCredits: $second, completedSubexercises: []}
            ]}) { success correctness } }"""

    @Test
    fun `a tutor logs the result of a student`() {
        val sheet = sheet()
        members(student.id)
        val response = run(tutor, log(6.0, 3.0, 3.0, student.id, sheet))
        assertThat(response.text("logAssignmentCompleted.success")).isEqualTo("true")
        val event = published.of<ContentProgressedEvent>().single()
        assertThat(event.userId).isEqualTo(student.id)
        assertThat(event.correctness).isEqualTo(0.6)
        assertThat(event.responses.map { it.response }).containsExactly(0.6f, 1f, 0f, 0.6f)

        assertThat(stored().numbers("getGradingsForAssignment[*].achievedCredits")).containsExactly(6.0)

        run(tutor, log(7.0, 3.0, 3.0, student.id, sheet)).failsWith("InvalidInputException", "add up")
        run(tutor, log(6.0, 3.0, 3.0, null, sheet)).failsWith("InvalidInputException", "Name the student")
        run(student, log(6.0, 3.0, 3.0, null, sheet)).failsWith("NoAccessToCourseException")
        run(tutor, log(6.0, 3.0, 3.0, UUID.randomUUID(), sheet)).failsWith("InvalidInputException", "not a student")
        run(student, log(6.0, 3.0, 3.0, student.id, sheet)).failsWith("NoAccessToCourseException")
        assertThat(published.of<ContentProgressedEvent>()).hasSize(1)
    }

    @Test
    fun `tutors see all gradings, students their own once it is complete`() {
        val (a, b, plain) = sheet().cells()
        val other = UUID.randomUUID()
        members(student.id, other)
        val saved = save(credits(student.id, a to 2.0, b to 1.5, plain to 4.0), credits(other, a to 2.0, plain to null))
        assertThat(saved.path("saveGradings[*].studentId").entityList(UUID::class.java).get()).containsExactly(student.id, other)
        saved.path("saveGradings[1].achievedCredits").valueIsNull()

        assertThat(stored().path("getGradingsForAssignment[*].studentId").entityList(UUID::class.java).get()).containsExactlyInAnyOrder(student.id, other)
        val own = stored(student)
        assertThat(own.path("getGradingsForAssignment[*].studentId").entityList(UUID::class.java).get()).containsExactly(student.id)
        assertThat(own.numbers("getGradingsForAssignment[*].achievedCredits")).containsExactly(7.5)
        assertThat(own.numbers("getGradingsForAssignment[0].exerciseGradings[*].achievedCredits")).containsExactly(3.5, 4.0)
        assertThat(own.numbers("getGradingsForAssignment[0].exerciseGradings[0].subexerciseGradings[*].achievedCredits")).containsExactly(2.0, 1.5)
        stored(student.copy(id = other)).path("getGradingsForAssignment").entityList(Any::class.java).hasSize(0)
        stored(stranger).failsWith("NoAccessToCourseException")
    }

    @Test
    fun `progress is published once everything is graded, and again only for another result`() {
        val (a, b, plain) = sheet().cells()
        members(student.id)
        save(credits(student.id, a to 3.0, plain to 3.0)).errors().verify()
        assertThat(correctness()).isEmpty()
        // cells that are not named stay as they are
        repeat(2) { save(credits(student.id, b to 0.0)).errors().verify() }
        assertThat(correctness()).containsExactly(0.6)
        save(credits(student.id, plain to 4.0)).errors().verify()
        assertThat(correctness()).containsExactly(0.6, 0.7)
        assertThat(published.of<ContentProgressedEvent>().last().responses.map { it.response }).containsExactly(0.6f, 1f, 0f, 0.8f)
    }

    @Test
    fun `a grading can be removed, and entering it again is no new result`() {
        val (a, b, plain) = sheet().cells()
        members(student.id)
        val grading = credits(student.id, a to 3.0, b to 2.0, plain to 3.0)
        save(grading).errors().verify()
        val removed = save(credits(student.id, a to null, b to null, plain to null))
        removed.path("saveGradings[0].achievedCredits").valueIsNull()
        removed.path("saveGradings[0].date").valueIsNull()
        removed.path("saveGradings[0].exerciseGradings").entityList(Any::class.java).hasSize(0)
        listOf(tutor, student).forEach { stored(it).path("getGradingsForAssignment").entityList(Any::class.java).hasSize(0) }
        save(grading).errors().verify()
        assertThat(correctness()).containsExactly(0.8)
    }

    @Test
    fun `an assignment without exercises has only a total`() {
        assignments.save(AssignmentEntity(assessmentId, courseId, AssignmentType.PHYSICAL_TEST, totalCredits = 10.0))
        members(student.id)
        save(total(student.id, 10.5)).failsWith("InvalidInputException", "between 0 and 10")
        save(credits(student.id, UUID.randomUUID() to 1.0)).failsWith("MeitrexNotFoundException")
        assertThat(save(total(student.id, 9.5)).numbers("saveGradings[*].achievedCredits")).containsExactly(9.5)
        save(total(student.id, null)).path("saveGradings[0].achievedCredits").valueIsNull()
        assertThat(correctness()).containsExactly(0.95)
    }

    @Test
    fun `refuses wrong gradings and then saves nothing of the call`() {
        val sheet = sheet()
        val (a, b, plain) = sheet.cells()
        val other = UUID.randomUUID()
        every { courses.membershipsInCourse(courseId) } returns
            listOf(student.id to UserRoleInCourse.STUDENT, other to UserRoleInCourse.STUDENT, tutor.id to UserRoleInCourse.TUTOR)
                .map { (id, role) -> CourseMembership(id, courseId, role, mockk()) }
        val right = credits(other, a to 1.0, b to 1.0, plain to 1.0)
        listOf(
            credits(student.id, a to 3.5) to "between 0 and 3",
            credits(student.id, a to -1.0) to "between 0 and 3",
            credits(student.id, a to 1.0, a to 2.0) to "more than once",
            credits(student.id, sheet.exercises[0].itemId to 5.0) to "Grade the subexercises",
            total(student.id, 5.0) to "sum of the exercises",
            credits(UUID.randomUUID(), a to 1.0) to "not a student",
            credits(tutor.id, a to 1.0) to "not a student",
            credits(other, a to 1.0) to "more than once",
        ).forEach { (wrong, message) -> save(right, wrong).failsWith("InvalidInputException", message) }
        save(right, credits(student.id, UUID.randomUUID() to 1.0)).failsWith("MeitrexNotFoundException")
        save(*Array(201) { credits(UUID.randomUUID(), a to 1.0) }).failsWith("InvalidInputException", "At most 200")
        save(right, by = student).failsWith("NoAccessToCourseException")
        save(right, by = stranger).failsWith("NoAccessToCourseException")
        assertThat(gradings.count()).isZero()
        assertThat(published.all).isEmpty()
    }

    @Test
    fun `tutors who grade at the same time keep each other's credits`() {
        val (a, b, plain) = sheet().cells()
        val students = List(20) { UUID.randomUUID() }
        members(*students.toTypedArray())
        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            listOf(
                students.map { credits(it, a to 1.0) },
                students.reversed().map { credits(it, b to 1.0) },
                students.shuffled().map { credits(it, plain to 1.0) },
            ).map { executor.submit(Callable { save(*it.toTypedArray()) }) }.forEach { it.get().errors().verify() }
        }
        assertThat(stored().numbers("getGradingsForAssignment[*].achievedCredits")).hasSize(20).containsOnly(3.0)
        students.forEach { assertThat(correctness(it)).containsExactly(0.3) }
    }

    @Test
    fun `reaching exactly the required percentage passes`() {
        assignments.save(AssignmentEntity(assessmentId, courseId, AssignmentType.PHYSICAL_TEST, totalCredits = 20.0, requiredPercentage = 0.55))
        members(student.id)
        save(total(student.id, 11.0)).errors().verify()
        assertThat(published.of<ContentProgressedEvent>().single().success).isTrue()
    }

    @Test
    fun `a code assignment is graded only by the programming module`() {
        assignmentApi.createCodeAssignment(courseId, assessmentId, 20.0, 0.4)
        assertThat(published.all).isEmpty()
        assignmentApi.upsertCodeGrading(CodeGrading(assessmentId, student.id, null, null))
        assignmentApi.upsertCodeGrading(CodeGrading(assessmentId, student.id, 15.0, null))
        val response = run(student, """{ getGradingsForAssignment(assessmentId: "$assessmentId") { achievedCredits } }""")
        assertThat(response.text("getGradingsForAssignment[0].achievedCredits")).isEqualTo("15.0")
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        assertThat(assignmentApi.assignment(assessmentId)!!.assignmentType).isEqualTo(AssignmentType.CODE_ASSIGNMENT)
        assertThat(assignmentApi.assignment(UUID.randomUUID())).isNull()

        run(tutor, """mutation { logAssignmentCompleted(input: {assessmentId: "$assessmentId", achievedCredits: 20, completedExercises: []}) { success } }""")
            .failsWith("InvalidInputException", "graded automatically")
        save(total(student.id, 20.0)).failsWith("InvalidInputException", "graded automatically")
        run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            createExercise(input: {itemId: "${UUID.randomUUID()}", totalExerciseCredits: 1, subexercises: []}) { itemId } } }""")
            .failsWith("InvalidInputException", "no exercises")
        run(admin, """mutation { updateAssignment(assessmentId: "$assessmentId", input: {requiredPercentage: 0.9}) { requiredPercentage } }""")
            .path("updateAssignment.requiredPercentage").entity(Double::class.java).isEqualTo(0.9)
        for (field in listOf("totalCredits: 10", "description: \"new\"", "date: \"2026-10-01T00:00:00Z\"")) {
            update(field).failsWith("InvalidInputException", "in the exercise itself")
        }
        assertThat(published.of<AssessmentContentMutatedEvent>()).isEmpty()
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
    }

    private fun update(fields: String, by: LoggedInUser = admin) = run(by, """mutation {
        updateAssignment(assessmentId: "$assessmentId", input: {$fields}) { date description totalCredits requiredPercentage } }""")

    @Test
    fun `date and description can change, and what is not named stays`() {
        sheet()
        val changed = update("""date: "2026-10-01T00:00:00Z", description: "<p>Trees</p>"""")
        assertThat(changed.text("updateAssignment.date")).startsWith("2026-10-01T00:00")
        assertThat(published.of<AssessmentContentMutatedEvent>().last().taskInformationList.single().publicText).contains("Description: Trees")
        val kept = update("requiredPercentage: 0.7, date: null, totalCredits: 10")
        assertThat(kept.text("updateAssignment.date")).startsWith("2026-10-01T00:00")
        assertThat(kept.text("updateAssignment.description")).isEqualTo("<p>Trees</p>")
        val cleared = update("description: \"\"")
        cleared.path("updateAssignment.description").valueIsNull()
        assertThat(cleared.text("updateAssignment.requiredPercentage")).isEqualTo("0.7")
        update("totalCredits: 11").failsWith("InvalidInputException", "sum of the exercises")
        update("description: \"mine\"", by = tutor).failsWith("NoAccessToCourseException")
    }

    @Test
    fun `the total credits without exercises can change, but not below what was given`() {
        assignments.save(AssignmentEntity(assessmentId, courseId, AssignmentType.PHYSICAL_TEST, totalCredits = 10.0))
        val other = UUID.randomUUID()
        members(student.id, other)
        save(total(student.id, 8.0), total(other, 2.0)).errors().verify()
        update("totalCredits: 7.5, description: \"not saved\"").failsWith("InvalidInputException", "already has 8.0 points")
        update("totalCredits: 0").failsWith("InvalidInputException", "more than 0")
        update("totalCredits: 1e9").failsWith("InvalidInputException", "at most")
        val changed = update("totalCredits: 8")
        assertThat(changed.text("updateAssignment.totalCredits")).isEqualTo("8.0")
        changed.path("updateAssignment.description").valueIsNull()
        assertThat(correctness()).containsExactly(0.8, 1.0)
        assertThat(correctness(other)).containsExactly(0.2, 0.25)
    }

    @Test
    fun `exercises and their parts can be put in another order`() {
        val sheet = sheet()
        val (first, second) = sheet.exercises.map { it.itemId }
        val (a, b, plain) = sheet.cells()
        members(student.id)
        save(credits(student.id, a to 1.0, b to 1.0, plain to 1.0)).errors().verify()
        val mutate = { by: LoggedInUser, change: String -> run(by, """mutation { mutateAssignment(assessmentId: "$assessmentId") { $change } }""") }
        val exercises = { ids: List<UUID> -> "updateExerciseOrder(itemIds: [${ids.joinToString { "\"$it\"" }}]) { exercises { itemId } }" }
        val parts = { exercise: UUID, ids: List<UUID> ->
            "updateSubexerciseOrder(exerciseId: \"$exercise\", itemIds: [${ids.joinToString { "\"$it\"" }}]) { subexercises { itemId } }"
        }
        val changed = mutate(admin, exercises(listOf(second, first)) + parts(first, listOf(b, a)))
        assertThat(changed.path("mutateAssignment.updateExerciseOrder.exercises[*].itemId").entityList(UUID::class.java).get()).containsExactly(second, first)
        assertThat(changed.path("mutateAssignment.updateSubexerciseOrder.subexercises[*].itemId").entityList(UUID::class.java).get()).containsExactly(b, a)
        val stored = run(student, """{ findAssignmentsByAssessmentIds(assessmentIds: ["$assessmentId"]) { exercises { itemId subexercises { itemId } } } }""")
        assertThat(stored.path("findAssignmentsByAssessmentIds[0].exercises[*].itemId").entityList(UUID::class.java).get()).containsExactly(second, first)
        assertThat(stored.path("findAssignmentsByAssessmentIds[0].exercises[1].subexercises[*].itemId").entityList(UUID::class.java).get()).containsExactly(b, a)
        assertThat(correctness()).containsExactly(0.3)

        for (wrong in listOf(listOf(first), listOf(first, first), listOf(first, second, first), listOf(first, a), emptyList())) {
            mutate(admin, exercises(wrong)).failsWith("InvalidInputException", "every exercise")
        }
        mutate(admin, parts(first, listOf(a, plain))).failsWith("InvalidInputException", "every subexercise")
        mutate(admin, parts(UUID.randomUUID(), emptyList())).failsWith("MeitrexNotFoundException")
        mutate(tutor, exercises(listOf(first, second))).failsWith("NoAccessToCourseException")
    }

    @Test
    fun `another order of fractional credits is no new result`() {
        val ids = List(3) { UUID.randomUUID() }
        val sheet = AssignmentEntity(assessmentId, courseId, AssignmentType.EXERCISE_SHEET, totalCredits = 0.6)
        ids.zip(listOf(0.1, 0.2, 0.3)).forEach { (id, credits) -> sheet.exercises += AssignmentExerciseEntity(id, credits) }
        assignments.save(sheet)
        members(student.id)
        save(credits(student.id, *ids.map { it to 0.1 }.toTypedArray())).errors().verify()
        run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            updateExerciseOrder(itemIds: ["${ids[1]}", "${ids[0]}", "${ids[2]}"]) { totalCredits } } }""").errors().verify()
        assertThat(correctness()).hasSize(1)
    }

    @Test
    fun `the total credits of a code assignment can change, and only those`() {
        assignmentApi.createCodeAssignment(courseId, assessmentId, 20.0, 0.4)
        assignmentApi.upsertCodeGrading(CodeGrading(assessmentId, student.id, 15.0, null))
        assignmentApi.changeCodeCredits(assessmentId, 8.0)
        for (wrong in listOf(0.0, -1.0, 1e9, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThatThrownBy { assignmentApi.changeCodeCredits(assessmentId, wrong) }.isInstanceOf(InvalidInputException::class.java)
            assertThatThrownBy { assignmentApi.createCodeAssignment(courseId, UUID.randomUUID(), wrong, null) }.isInstanceOf(InvalidInputException::class.java)
        }
        assertThat(assignmentApi.assignment(assessmentId)!!.totalCredits).isEqualTo(8.0)
        assertThat(assignmentApi.assignment(assessmentId)!!.requiredPercentage).isEqualTo(0.4)
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        assertThatThrownBy { assignmentApi.changeCodeCredits(UUID.randomUUID(), 8.0) }.isInstanceOf(MeitrexNotFoundException::class.java)

        val test = UUID.randomUUID()
        assignments.save(AssignmentEntity(test, courseId, AssignmentType.PHYSICAL_TEST, totalCredits = 10.0))
        assertThatThrownBy { assignmentApi.changeCodeCredits(test, 8.0) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `code assignments are only created with a programming exercise`() {
        createdAssignment()
        run(admin, create(4.0).replace("EXERCISE_SHEET", "CODE_ASSIGNMENT")).failsWith("InvalidInputException", "createProgrammingAssessment")
        assertThat(assignments.count()).isZero()
    }

    @Test
    fun `changing the totals or the required percentage reports progress of those whose result changes`() {
        val sheet = sheet()
        val (a, b, plain) = sheet.cells()
        val best = UUID.randomUUID()
        members(student.id, best)
        save(credits(student.id, a to 3.0, b to 0.0, plain to 3.0), credits(best, a to 3.0, b to 2.0, plain to 5.0)).errors().verify()
        fun results(id: UUID) = published.of<ContentProgressedEvent>().filter { it.userId == id }.map { it.success to it.correctness }

        // 6 of 10 no longer pass; 10 of 10 still do, so nothing is reported for them
        repeat(2) { run(admin, """mutation { updateAssignment(assessmentId: "$assessmentId", input: {requiredPercentage: 0.7}) { requiredPercentage } }""").errors().verify() }
        assertThat(results(student.id)).containsExactly(true to 0.6, false to 0.6)
        assertThat(results(best)).containsExactly(true to 1.0)

        run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            updateExercise(input: {itemId: "$plain", totalExerciseCredits: 15, subexercises: []}) { itemId } } }""").errors().verify()
        assertThat(results(student.id).last()).isEqualTo(false to 0.3)
        assertThat(results(best).last()).isEqualTo(false to 0.5)
    }

    @Test
    fun `credits for deleted exercises are taken off`() {
        val sheet = sheet()
        val (a, b, plain) = sheet.cells()
        members(student.id)
        save(credits(student.id, a to 3.0, b to 1.0, plain to 2.0)).errors().verify()
        run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            deleteExercise(itemId: "$plain") deleteSubexercise(itemId: "$b") } }""").errors().verify()
        assertThat(published.of<ContentProgressedEvent>().map { it.correctness }).containsExactly(0.6, 0.8, 1.0)
        run(student, """{ getGradingsForAssignment(assessmentId: "$assessmentId") { achievedCredits } }""")
            .path("getGradingsForAssignment[0].achievedCredits").entity(Double::class.java).isEqualTo(3.0)
    }

    @Test
    fun `a new exercise makes gradings incomplete until it is graded`() {
        val sheet = sheet()
        val (a, b, plain) = sheet.cells()
        members(student.id)
        save(credits(student.id, a to 3.0, b to 2.0, plain to 5.0)).errors().verify()
        run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") {
            createExercise(input: {itemId: "${UUID.randomUUID()}", totalExerciseCredits: 10, subexercises: []}) { itemId } } }""").errors().verify()
        stored().path("getGradingsForAssignment[0].achievedCredits").valueIsNull()
        assertThat(correctness()).containsExactly(1.0)
        save(credits(student.id, added.single().first to 0.0)).errors().verify()
        assertThat(correctness()).containsExactly(1.0, 0.5)
    }

    @Test
    fun `other assignments cannot be graded as code`() {
        sheet()
        assertThatThrownBy { assignmentApi.upsertCodeGrading(CodeGrading(assessmentId, student.id, 1.0, null)) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `deleting the content deletes assignment and gradings`() {
        val sheet = sheet()
        members(student.id)
        save(credits(student.id, sheet.cells().first() to 3.0)).errors().verify()
        repeat(2) { events.publish(ContentChangeEvent(listOf(assessmentId), CrudOperation.DELETE)) }
        await().untilAsserted {
            assertThat(assignments.count()).isZero()
            assertThat(gradings.count()).isZero()
        }
    }

    @Test
    fun `the grades of a user are deleted, in one course or everywhere`() {
        val other = UUID.randomUUID()
        val cells = sheet().cells()
        members(student.id, other)
        save(credits(student.id, cells[0] to 1.0), credits(other, cells[0] to 2.0)).errors().verify()
        fun rows(user: UUID) = listOf("grading", "item_grading")
            .map { jdbc.queryForObject("select count(*) from assignment.$it where student_id = ?", Int::class.java, user) }
        fun delete(course: UUID?) {
            events.publish(UserDataDeletionEvent(student.id, course))
            await().untilAsserted { assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero() }
        }

        every { courses.membershipsOfUser(student.id) } returns emptyList()
        delete(UUID.randomUUID())
        assertThat(rows(student.id)).containsExactly(1, 1)
        delete(courseId)
        assertThat(rows(student.id)).containsExactly(0, 0)
        save(credits(student.id, cells[0] to 1.0)).errors().verify()
        repeat(2) { delete(null) }
        assertThat(rows(student.id)).containsExactly(0, 0)
        assertThat(rows(other)).containsExactly(1, 1)
    }

    @Test
    fun `students see of a locked sheet only what the course page shows, until they have a result`() {
        val sheet = sheet()
        sheet.description = "Prove it"
        sheet.date = OffsetDateTime.parse("2026-10-01T00:00:00Z")
        assignments.save(sheet)
        val query = """{ findAssignmentsByAssessmentIds(assessmentIds: ["$assessmentId"]) {
            assignmentType date description totalCredits requiredPercentage exercises { number } } }"""
        val path = "findAssignmentsByAssessmentIds[0]"
        every { contents.contentIdsAvailableTo(student.id, listOf(courseId)) } returns emptyList()
        val locked = run(student, query)
        assertThat(locked.text(path)).contains("EXERCISE_SHEET", "date=2026-10-01").contains("description=null", "totalCredits=null", "requiredPercentage=null", "exercises=[]")
        assertThat(run(tutor, query).text("$path.description")).isEqualTo("Prove it")

        members(student.id)
        val (first, second, third) = sheet.cells()
        save(credits(student.id, first to 1.0)).errors().verify()
        run(student, query).path("$path.description").valueIsNull()
        save(credits(student.id, second to 1.0, third to 1.0)).errors().verify()
        assertThat(run(student, query).text("$path.description")).isEqualTo("Prove it")
    }

    // --- what students hear ---

    private fun grades() = published.of<NotificationEvent>().filter { it.serverSource == ServerSource.GRADE }.toList()

    @Test
    fun `students hear of a complete grading and of other points, not of a part`() {
        val (a, b, plain) = sheet().cells()
        val other = UUID.randomUUID()
        members(student.id, other)
        save(credits(student.id, a to 2.0, plain to 3.0)).errors().verify()
        assertThat(grades()).isEmpty()
        repeat(2) { save(credits(student.id, b to 1.0), credits(other, a to 1.0, b to 1.0, plain to 1.0)).errors().verify() }
        with(grades().single()) {
            assertThat(title).isEqualTo("Graded: Library")
            assertThat(userIds).containsExactlyInAnyOrder(student.id, other)
            assertThat(link).isEqualTo("/courses/$courseId/assignment/$assessmentId")
            assertThat(message).isEmpty()
        }
        // the same sum in another way
        save(credits(student.id, a to 1.0, b to 2.0)).errors().verify()
        assertThat(grades().drop(1).map { it.title to it.userIds }).containsExactly("Points changed: Library" to listOf(student.id))

        assertThat(published.of<NotificationsWithdrawnEvent>()).isEmpty()
        repeat(2) { save(credits(student.id, plain to null)).errors().verify() }
        assertThat(published.of<NotificationsWithdrawnEvent>().map { it.objectIds to it.userIds }).containsExactly(listOf(assessmentId) to listOf(student.id))
        save(credits(student.id, plain to 3.0)).errors().verify()
        assertThat(grades().drop(2).map { it.title to it.userIds }).containsExactly("Graded: Library" to listOf(student.id))
    }

    @Test
    fun `a changed sheet tells those whose points are others, and takes back what is incomplete now`() {
        val (a, b, plain) = sheet().cells()
        val other = UUID.randomUUID()
        members(student.id, other)
        save(credits(student.id, a to 2.0, b to 1.0, plain to 3.0), credits(other, a to 2.0, b to 1.0, plain to 0.0)).errors().verify()
        fun change(mutation: String) = run(admin, """mutation { mutateAssignment(assessmentId: "$assessmentId") { $mutation } }""").errors().verify()
        change("""deleteExercise(itemId: "$plain")""")
        assertThat(grades().drop(1).map { it.title to it.userIds }).containsExactly("Points changed: Library" to listOf(student.id))
        change("""createExercise(input: {itemId: "${UUID.randomUUID()}", totalExerciseCredits: 10, subexercises: []}) { itemId }""")
        assertThat(published.of<NotificationsWithdrawnEvent>().single().userIds).containsExactlyInAnyOrder(student.id, other)
        assertThat(grades()).hasSize(2)
    }
}
