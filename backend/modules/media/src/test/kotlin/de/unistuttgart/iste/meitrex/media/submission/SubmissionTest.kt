package de.unistuttgart.iste.meitrex.media.submission

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationsWithdrawnEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.SubmissionCompletedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionAssessment
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.media.MediaTest
import de.unistuttgart.iste.meitrex.media.upload.Uploads
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch

class SubmissionTest(
    @Autowired val publisher: DomainEvents,
    @Autowired val uploads: Uploads,
    @Autowired val transaction: TransactionTemplate,
) : MediaTest() {
    private val course = UUID.randomUUID()
    private val lecturer = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
    private val tutor = userInCourse(course, UserRoleInCourse.TUTOR)
    private val tutorElsewhere = userInCourse(UUID.randomUUID(), UserRoleInCourse.TUTOR)
    private val student = userInCourse(course)
    private val classmate = userInCourse(course)
    private val outsider = userInCourse(UUID.randomUUID(), UserRoleInCourse.ADMINISTRATOR)

    private fun createMutation(chapter: UUID, end: OffsetDateTime) = """mutation { createSubmissionAssessment(
        assessmentInput: {metadata: {name: "x", type: SUBMISSION, suggestedDate: "2026-01-01T00:00:00Z", rewardPoints: 1, chapterId: "$chapter"},
            assessmentMetadata: {skillPoints: 1, skillTypes: [APPLY]}},
        submissionExerciseInput: {endDate: "$end", tasks: []}) { id dueDate } }"""

    private fun createExercise(): UUID {
        val chapter = UUID.randomUUID()
        val assessment = SubmissionAssessment(
            id = UUID.randomUUID(), assessmentMetadata = mockk(), metadata = mockk(), userProgressData = mockk(), progressDataForUser = mockk(),
            items = emptyList(), isAvailableToBeWorkedOn = true, required = true,
        )
        every { courses.courseIdOfChapter(chapter) } returns course
        every { contents.createAssessment(course, any()) } returns assessment
        val end = OffsetDateTime.now().plusDays(1)
        val created = lecturer.run(createMutation(chapter, end))
        created.path("createSubmissionAssessment.dueDate").entity(OffsetDateTime::class.java).satisfies { assertThat(it).isCloseTo(end, within(1, ChronoUnit.SECONDS)) }
        return created.id("createSubmissionAssessment.id")
    }

    private fun addTask(exercise: UUID, number: Int = 1, maxScore: Int = 10, inner: UUID = exercise) = """mutation { mutateSubmission(assessmentId: "$exercise") {
        addTask(assessmentId: "$inner", submissionInput: {number: $number, name: "Task $number", maxScore: $maxScore},
            item: {associatedSkills: [], associatedBloomLevels: [APPLY]}) { tasks { number } modifiedTask { itemId } } } }"""

    private fun createTask(exercise: UUID, number: Int = 1, maxScore: Int = 10): UUID {
        val item = Item(UUID.randomUUID(), emptyList(), emptyList())
        every { contents.addItem(exercise, any()) } returns item
        return lecturer.run(addTask(exercise, number, maxScore)).id("mutateSubmission.addTask.modifiedTask.itemId").also { assertThat(it).isEqualTo(item.id) }
    }

    private fun solve(exercise: UUID) = """mutation { uploadSolution(solution: {courseId: "$course", submissionExerciseId: "$exercise"})
        { id userId result { id status results { itemId score } } } }"""

    private fun createSolution(exercise: UUID, user: LoggedInUser = student) = user.run(solve(exercise)).id("uploadSolution.id")

    private fun addFile(exercise: UUID, solution: UUID, name: String = "a.pdf", size: Long = 10) =
        """mutation { createSolutionFile(name: "$name", solutionId: "$solution", assessmentId: "$exercise", fileSize: $size) { id uploadUrl downloadUrl uploaded } }"""

    private fun confirm(file: UUID) = """mutation { confirmSubmissionFileUpload(fileId: "$file") { uploaded downloadUrl } }"""

    private fun forStudent(exercise: UUID) = """{ submissionExerciseByUser(assessmentId: "$exercise") {
        files { id downloadUrl } tasks { itemId } solutions { id submissionDate files { id name uploaded downloadUrl uploadUrl } } } }"""

    private fun forLecturer(exercise: UUID) = """{ submissionExerciseForLecturer(assessmentId: "$exercise") { solutions { id userId } } }"""

    /** Names a course and an assessment that do not fit the solution: neither may count. */
    private fun grade(solution: UUID, status: String, vararg scores: Pair<UUID, Int?>) = """mutation { updateResult(result: {id: "$solution",
        assessmentId: "${UUID.randomUUID()}", courseId: "${outsider.courseMemberships.single().courseId}", status: $status,
        results: [${scores.joinToString { """{itemId: "${it.first}", score: ${it.second}}""" }}]}) { status results { itemId score } } }"""

    private fun closeExercise(id: UUID) = jdbc.update("update media.submission_exercise set end_date = now() - interval '5 minutes' where assessment_id = ?", id)

    @Test
    fun `creates both halves and tells the course`() {
        val exercise = createExercise()
        val notification = events.of<NotificationEvent>().single()
        assertThat(notification.link).isEqualTo("/courses/$course/submissions/$exercise")
        assertThat(notification.courseId).isEqualTo(course)
        assertThat(notification.title).isEqualTo("New submission: x")
        val chapter = UUID.randomUUID()
        every { courses.courseIdOfChapter(chapter) } returns course
        assertThat(student.errorOf(createMutation(chapter, OffsetDateTime.now()))).isEqualTo("NO_ACCESS")
    }

    @Test
    fun `tasks are changed together with their items`() {
        val exercise = createExercise()
        val second = createTask(exercise, number = 2)
        val first = createTask(exercise, number = 1)
        assertThat(student.run(forStudent(exercise)).ids("submissionExerciseByUser.tasks[*].itemId")).containsExactly(first, second)
        assertThat(lecturer.errorOf(addTask(exercise, number = 2))).isEqualTo("InvalidInputException")
        assertThat(student.errorOf(addTask(exercise))).isEqualTo("NO_ACCESS")
        assertThat(lecturer.errorOf(addTask(exercise, number = 3, inner = UUID.randomUUID()))).isEqualTo("InvalidInputException")

        val inputs = mutableListOf<ItemInput>()
        every { contents.updateItem(exercise, capture(inputs)) } answers { Item(inputs.last().id!!, emptyList(), emptyList()) }
        val update = lecturer.run("""mutation { mutateSubmission(assessmentId: "$exercise") { updateTask(assessmentId: "$exercise",
            submissionInput: {itemId: "$first", number: 3, name: "New", maxScore: 5}, item: {associatedSkills: [], associatedBloomLevels: []})
            { modifiedTask { name maxScore } tasks { itemId } } } }""")
        assertThat(update.text("mutateSubmission.updateTask.modifiedTask.maxScore")).isEqualTo("5")
        assertThat(update.ids("mutateSubmission.updateTask.tasks[*].itemId")).containsExactly(second, first)
        assertThat(inputs.single().id).isEqualTo(first)

        lecturer.run("""mutation { mutateSubmission(assessmentId: "$exercise") { removeTask(itemId: "$first") { tasks { itemId } } } }""")
            .ids("mutateSubmission.removeTask.tasks[*].itemId").let { assertThat(it).containsExactly(second) }
        assertThat(events.of<ItemChangeEvent>()).containsExactly(ItemChangeEvent(first, CrudOperation.DELETE))
    }

    @Test
    fun `the end date can be moved, but not that of another exercise`() {
        val exercise = createExercise()
        fun move(inner: UUID) = """mutation { mutateSubmission(assessmentId: "$exercise") {
            mutateSubmission(assessmentId: "$inner", input: {endDate: "2020-01-01T00:00:00Z"}) { endDate } } }"""
        assertThat(lecturer.errorOf(move(createExercise()))).isEqualTo("InvalidInputException")
        assertThat(lecturer.run(move(exercise)).text("mutateSubmission.mutateSubmission.endDate")).startsWith("2020-01-01")
        assertThat(student.errorOf(solve(exercise))).isEqualTo("DEADLINE_PASSED")
    }

    @Test
    fun `students see only what they handed in themselves`() {
        val exercise = createExercise()
        val own = createSolution(exercise)
        val foreign = createSolution(exercise, classmate)
        assertThat(student.run(forStudent(exercise)).ids("submissionExerciseByUser.solutions[*].id")).containsExactly(own)
        assertThat(lecturer.run(forLecturer(exercise)).ids("submissionExerciseForLecturer.solutions[*].id")).containsExactly(own, foreign)
        assertThat(student.errorOf(forLecturer(exercise))).isEqualTo("NO_ACCESS")
        assertThat(outsider.errorOf(forStudent(exercise))).isEqualTo("NO_ACCESS")
        // the course id in the input does not count
        assertThat(outsider.errorOf(solve(exercise).replace("$course", "${outsider.courseMemberships.single().courseId}"))).isEqualTo("NO_ACCESS")
        assertThat(student.errorOf(addFile(exercise, foreign))).isEqualTo("NOT_FOUND")
    }

    @Test
    fun `a file is handed in, confirmed and downloaded`() {
        val exercise = createExercise()
        val solution = createSolution(exercise)
        assertThat(student.errorOf(addFile(exercise, solution, "virus.exe"))).isEqualTo("FILE_TYPE_NOT_ALLOWED")
        val created = student.run(addFile(exercise, solution))
        val file = created.id("createSolutionFile.id")
        assertThat(created.text("createSolutionFile.uploaded")).isEqualTo("false")
        created.path("createSolutionFile.downloadUrl").valueIsNull()
        assertThat(student.errorOf(confirm(file))).isEqualTo("UPLOAD_NOT_FOUND")

        storage.upload(created.text("createSolutionFile.uploadUrl"))
        assertThat(classmate.errorOf(confirm(file))).isEqualTo("NOT_FOUND")
        assertThat(student.run(confirm(file)).text("confirmSubmissionFileUpload.uploaded")).isEqualTo("true")
        val shown = student.run(forStudent(exercise))
        assertThat(shown.text("submissionExerciseByUser.solutions[0].files[0].downloadUrl")).startsWith("public:save/submissions/$file/")
        shown.path("submissionExerciseByUser.solutions[0].files[0].uploadUrl").valueIsNull().path("submissionExerciseByUser.solutions[0].submissionDate").hasValue()

        student.run("""mutation { deleteSolutionFile(fileId: "$file", solutionId: "$solution") { id } }""").id("deleteSolutionFile.id")
        assertThat(count("submission_file") + stored().size).isZero()
    }

    @Test
    fun `a file counts if it arrived before the deadline, whenever it is noticed`() {
        val exercise = createExercise()
        val solution = createSolution(exercise)
        val (inTime, late) = List(2) { student.run(addFile(exercise, solution)) }
        closeExercise(exercise)
        storage.upload(inTime.text("createSolutionFile.uploadUrl"), at = Instant.now().minusSeconds(3600))
        storage.upload(late.text("createSolutionFile.uploadUrl"))
        assertThat(student.errorOf(confirm(late.id("createSolutionFile.id")))).isEqualTo("DEADLINE_PASSED")
        assertThat(student.run(confirm(inTime.id("createSolutionFile.id"))).text("confirmSubmissionFileUpload.uploaded")).isEqualTo("true")
        assertThat(count("submission_file")).isEqualTo(1)

        // the accepted file stays, whatever is uploaded to its address
        val before = stored()
        assertThat(before).hasSize(1)
        storage.upload(inTime.text("createSolutionFile.uploadUrl"), etag = "v2", contentType = "text/html")
        jdbc.update("update media.pending_upload set next_check_at = now()")
        uploads.checkPending()
        assertThat(stored()).isEqualTo(before)
        assertThat(count("submission_file")).isEqualTo(1)
    }

    private fun delete(solution: UUID, file: UUID) = """mutation { deleteSolutionFile(fileId: "$file", solutionId: "$solution") { id } }"""

    @Test
    fun `the files of a graded solution stay as they were graded`() {
        val exercise = createExercise()
        val task = createTask(exercise)
        val solution = createSolution(exercise)
        val (graded, late) = List(2) { student.run(addFile(exercise, solution)) }
        val file = graded.id("createSolutionFile.id")
        storage.upload(graded.text("createSolutionFile.uploadUrl"))
        student.run(confirm(file)).text("confirmSubmissionFileUpload.uploaded")
        tutor.run(grade(solution, "failed", task to 1)).text("updateResult.status")

        assertThat(student.errorOf(delete(solution, file))).isEqualTo("ALREADY_GRADED")
        assertThat(student.errorOf(addFile(exercise, solution))).isEqualTo("ALREADY_GRADED")
        storage.upload(late.text("createSolutionFile.uploadUrl")) // with an address from before
        assertThat(student.errorOf(confirm(late.id("createSolutionFile.id")))).isEqualTo("ALREADY_GRADED")
        assertThat(student.run(forStudent(exercise)).ids("submissionExerciseByUser.solutions[0].files[*].id")).containsExactly(file)
        assertThat(stored()).hasSize(1)

        // a draft again
        tutor.run(grade(solution, "pending")).text("updateResult.status")
        student.run(delete(solution, file)).id("deleteSolutionFile.id")
    }

    @Test
    fun `no file slips in while the grade is being published`() {
        val exercise = createExercise()
        val task = createTask(exercise)
        fun confirmWhile(gradeOf: (UUID) -> Unit): String {
            val solution = createSolution(exercise)
            val file = student.run(addFile(exercise, solution))
            storage.upload(file.text("createSolutionFile.uploadUrl"))
            storage.afterCopy = { gradeOf(solution) }
            return student.errorOf(confirm(file.id("createSolutionFile.id"))).also {
                assertThat(student.run(forStudent(exercise)).ids("submissionExerciseByUser.solutions[*].files[*].id")).isEmpty()
                assertThat(stored()).isEmpty()
            }
        }
        // the file has been checked, then comes the grade, and only then the file is taken over
        assertThat(confirmWhile { tutor.run(grade(it, "passed", task to 1)).text("updateResult.status") }).isEqualTo("ALREADY_GRADED")

        // the same with a grade that is written, but not committed yet
        var grading: CompletableFuture<Void>? = null
        assertThat(
            confirmWhile { solution ->
                val written = CountDownLatch(1)
                grading = CompletableFuture.runAsync {
                    transaction.executeWithoutResult {
                        jdbc.queryForList("select 1 from media.submission_solution where id = ? for update", solution)
                        jdbc.update("update media.submission_solution set status = 'passed' where id = ?", solution)
                        written.countDown()
                        Thread.sleep(500)
                    }
                }
                written.await()
            },
        ).isEqualTo("ALREADY_GRADED")
        grading!!.get()
    }

    @Test
    fun `a grade is only for the files the tutor has seen`() {
        val exercise = createExercise()
        val task = createTask(exercise)
        val solution = createSolution(exercise)
        fun handIn(): UUID {
            val created = student.run(addFile(exercise, solution))
            storage.upload(created.text("createSolutionFile.uploadUrl"))
            return created.id("createSolutionFile.id").also { student.run(confirm(it)).text("confirmSubmissionFileUpload.uploaded") }
        }
        fun gradeHavingSeen(vararg files: UUID, status: String = "passed") =
            grade(solution, status, task to 1).replace("results: [", "fileIds: [${files.joinToString { "\"$it\"" }}], results: [")
        val seen = handIn()
        student.run(addFile(exercise, solution)).id("createSolutionFile.id") // never arrives, so nobody has to know of it
        val added = handIn()
        assertThat(tutor.errorOf(gradeHavingSeen(seen))).isEqualTo("FILES_CHANGED")
        student.run(delete(solution, seen)).id("deleteSolutionFile.id")
        assertThat(tutor.errorOf(gradeHavingSeen(seen))).isEqualTo("FILES_CHANGED")
        assertThat(events.of<ContentProgressedEvent>()).isEmpty()
        // a draft can be saved, and a published grade changed or taken back: the files are what they were
        tutor.run(gradeHavingSeen(seen, status = "pending")).text("updateResult.status")
        tutor.run(gradeHavingSeen(added)).text("updateResult.status")
    }

    @Test
    fun `one student cannot fill the store`() {
        change(MediaSettings.SUBMISSION_MAX_SIZE, 2)
        change(MediaSettings.SUBMISSION_TOTAL_SIZE, 3)
        val exercise = createExercise()
        val solution = createSolution(exercise)
        val mb = 1024L * 1024
        assertThat(student.errorOf(addFile(exercise, solution, size = 2 * mb + 1))).isEqualTo("FILE_TOO_LARGE")
        assertThat(student.errorOf(addFile(exercise, solution, size = 0))).isEqualTo("FILE_EMPTY")
        val first = student.run(addFile(exercise, solution, size = 2 * mb))
        assertThat(first.text("createSolutionFile.uploadUrl")).endsWith("&size=${2 * mb}")
        // counts for the whole exercise
        assertThat(student.errorOf(addFile(exercise, createSolution(exercise), size = mb + 1))).isEqualTo("LIMIT_REACHED")
        createSolution(exercise, classmate).let { classmate.run(addFile(exercise, it, size = 2 * mb)).id("createSolutionFile.id") }
        student.run(delete(solution, first.id("createSolutionFile.id"))).id("deleteSolutionFile.id")

        repeat(20) { student.run(addFile(exercise, solution)).id("createSolutionFile.id") }
        assertThat(student.errorOf(addFile(exercise, solution))).isEqualTo("LIMIT_REACHED")
        repeat(8) { createSolution(exercise) }
        assertThat(student.errorOf(solve(exercise))).isEqualTo("LIMIT_REACHED")
        // the course decides otherwise
        settings.set(MediaSettings.SUBMISSION_MAX_FILES.key, 21, course)
        settings.set(MediaSettings.SUBMISSION_MAX_HAND_INS.key, 11, course)
        student.run(addFile(exercise, solution)).id("createSolutionFile.id")
        createSolution(exercise)
        assertThat(student.errorOf(addFile(exercise, solution))).isEqualTo("LIMIT_REACHED")
    }

    @Test
    fun `adding and deleting again and again does not help`() {
        val exercise = createExercise()
        val solution = createSolution(exercise)
        repeat(60) { student.run(delete(solution, student.run(addFile(exercise, solution)).id("createSolutionFile.id"))).id("deleteSolutionFile.id") }
        assertThat(student.errorOf(addFile(exercise, solution))).isEqualTo("LIMIT_REACHED")
        change(MediaSettings.SUBMISSION_UPLOADS, 61)
        student.run(addFile(exercise, solution)).id("createSolutionFile.id")
        assertThat(student.errorOf(addFile(exercise, solution))).isEqualTo("LIMIT_REACHED")
        jdbc.update("update media.pending_upload set started_at = started_at - interval '1 hour'")
        student.run(addFile(exercise, solution)).id("createSolutionFile.id")
    }

    @Test
    fun `students see no points before the result is final`() {
        val exercise = createExercise()
        val task = createTask(exercise)
        val solution = createSolution(exercise)
        lecturer.run(grade(solution, "pending", task to 3)).text("updateResult.status")
        val scores = """{ submissionExerciseByUser(assessmentId: "$exercise") { solutions { result { status results { score } } } } }"""
        assertThat(student.run(scores).texts("submissionExerciseByUser.solutions[0].result.results[*].score")).isEmpty()
        assertThat(lecturer.run(scores.replace("ByUser", "ForLecturer")).texts("submissionExerciseForLecturer.solutions[0].result.results[*].score")).containsExactly("3")
        lecturer.run(grade(solution, "passed", task to 4)).text("updateResult.status")
        assertThat(student.run(scores).texts("submissionExerciseByUser.solutions[0].result.results[*].score")).containsExactly("4")
    }

    @Test
    fun `tutors see and grade what was handed in, but do not change the exercise`() {
        val exercise = createExercise()
        val task = createTask(exercise)
        val solution = createSolution(exercise)
        val file = student.run(addFile(exercise, solution))
        storage.upload(file.text("createSolutionFile.uploadUrl"))
        student.run(confirm(file.id("createSolutionFile.id"))).text("confirmSubmissionFileUpload.uploaded")

        val handIns = """{ submissionExerciseForLecturer(assessmentId: "$exercise") { solutions { files { downloadUrl } } } }"""
        assertThat(tutor.run(handIns).text("submissionExerciseForLecturer.solutions[0].files[0].downloadUrl")).isNotEmpty()
        for (status in listOf("pending", "passed", "pending", "failed")) {
            assertThat(tutor.run(grade(solution, status, task to 3)).text("updateResult.status")).isEqualTo(status)
        }
        for (person in listOf(tutorElsewhere, student, classmate)) {
            assertThat(person.errorOf(handIns)).isEqualTo("NO_ACCESS")
            assertThat(person.errorOf(grade(solution, "passed", task to 10))).isEqualTo("NO_ACCESS")
            assertThat(person.errorOf(grade(solution, "pending", task to null))).isEqualTo("NO_ACCESS")
        }
        val chapter = UUID.randomUUID()
        every { courses.courseIdOfChapter(chapter) } returns course
        for (change in listOf(
            createMutation(chapter, OffsetDateTime.now()), addTask(exercise, number = 2),
            """mutation { mutateSubmission(assessmentId: "$exercise") { removeTask(itemId: "$task") { assessmentId } } }""",
            """mutation { createExerciseFile(name: "sheet.pdf", assessmentId: "$exercise", fileSize: 10) { id } }""",
        )) assertThat(tutor.errorOf(change)).describedAs(change).isEqualTo("NO_ACCESS")
        assertThat(tutor.run(grade(solution, "pending")).texts("updateResult.results[*].score")).containsExactly("3")
    }

    @Test
    fun `no points entered is not the same as 0 points`() {
        val exercise = createExercise()
        val (first, second, third) = List(3) { createTask(exercise, number = it + 1) }
        val solution = createSolution(exercise)
        fun save(status: String, vararg scores: Pair<UUID, Int?>) =
            tutor.run(grade(solution, status, *scores)).path("updateResult.results[*].score").entityList(Any::class.java).get()

        assertThat(save("pending", first to 0)).containsExactly(0, null, null)
        assertThat(save("pending", second to 5)).containsExactly(0, 5, null)
        assertThat(save("pending", second to null)).containsExactly(0, null, null)

        tutor.run(grade(solution, "passed", first to 9)).errors().satisfy { errors ->
            assertThat(errors.single().extensions["code"]).isEqualTo("SCORES_MISSING")
            assertThat(errors.single().message).contains("2. Task 2", "3. Task 3").doesNotContain("Task 1")
        }
        assertThat(events.of<ContentProgressedEvent>()).isEmpty()
        assertThat(save("pending")).containsExactly(0, null, null) // nothing of the refused call was saved
        assertThat(save("failed", second to 0, third to 0)).containsExactly(0, 0, 0)
        assertThat(events.of<ContentProgressedEvent>().single().correctness).isZero()
    }

    @Test
    fun `students cannot start before the stage is open`() {
        val exercise = createExercise()
        createTask(exercise)
        lecturer.run("""mutation { createExerciseFile(name: "sheet.pdf", assessmentId: "$exercise", fileSize: 10) { id } }""").id("createExerciseFile.id")
        locked += exercise
        val hidden = student.run(forStudent(exercise))
        assertThat(hidden.ids("submissionExerciseByUser.tasks[*].itemId") + hidden.ids("submissionExerciseByUser.files[*].id")).isEmpty()
        assertThat(lecturer.run(forStudent(exercise)).ids("submissionExerciseByUser.tasks[*].itemId")).hasSize(1)
        assertThat(student.errorOf(solve(exercise))).isEqualTo("NOT_AVAILABLE")
        createSolution(exercise, lecturer)
        locked.clear()
        createSolution(exercise)
    }

    @Test
    fun `after the end nothing is handed in or taken back`() {
        val exercise = createExercise()
        val solution = createSolution(exercise)
        val file = student.run(addFile(exercise, solution)).id("createSolutionFile.id")
        val stillOpen = createExercise()
        closeExercise(exercise)
        assertThat(student.errorOf(addFile(exercise, solution))).isEqualTo("DEADLINE_PASSED")
        assertThat(student.errorOf(addFile(stillOpen, solution))).isEqualTo("NOT_FOUND")
        assertThat(student.errorOf("""mutation { deleteSolutionFile(fileId: "$file", solutionId: "$solution") { id } }""")).isEqualTo("DEADLINE_PASSED")
    }

    @Test
    fun `the student hears of a file that was too large, and files that never came disappear`() {
        val exercise = createExercise()
        val solution = createSolution(exercise)
        val large = student.run(addFile(exercise, solution, "large.pdf"))
        student.run(addFile(exercise, solution, "never.pdf")).id("createSolutionFile.id")
        storage.upload(large.text("createSolutionFile.uploadUrl"), size = 26L * 1024 * 1024)
        events.all.clear()
        fun check() {
            jdbc.update("update media.pending_upload set next_check_at = now()")
            uploads.checkPending()
        }
        check()
        val notification = events.of<NotificationEvent>().single()
        assertThat(notification.userIds).containsExactly(student.id)
        assertThat(notification.message).contains("large.pdf", "25 MB")
        assertThat(student.run(forStudent(exercise)).texts("submissionExerciseByUser.solutions[0].files[*].name")).containsExactly("never.pdf")
        jdbc.update("update media.pending_upload set started_at = now() - interval '25 hours'")
        check()
        assertThat(count("submission_file") + count("pending_upload") + stored().size).isZero()
    }

    @Test
    fun `characters that nobody sees are taken out of file names`() {
        val exercise = createExercise()
        val solution = createSolution(exercise)
        student.run(addFile(exercise, solution, """ my\u0000 \u202Efdp.\r\n\u2066pdf """))
        assertThat(student.run(forStudent(exercise)).texts("submissionExerciseByUser.solutions[0].files[*].name")).containsExactly("my fdp.pdf")
        assertThat(student.errorOf(addFile(exercise, solution, """\u202E\u0000"""))).isEqualTo("InvalidInputException")
    }

    @Test
    fun `files of the exercise are for everybody in the course and from administrators`() {
        val exercise = createExercise()
        val mutation = """mutation { createExerciseFile(name: "sheet.zip", assessmentId: "$exercise", fileSize: 10) { id uploadUrl } }"""
        assertThat(student.errorOf(mutation)).isEqualTo("NO_ACCESS")
        val created = lecturer.run(mutation)
        val file = created.id("createExerciseFile.id")
        storage.upload(created.text("createExerciseFile.uploadUrl"), contentType = "application/zip")
        assertThat(student.errorOf(confirm(file))).isEqualTo("NO_ACCESS")
        lecturer.run(confirm(file)).text("confirmSubmissionFileUpload.uploaded")
        assertThat(student.run(forStudent(exercise)).texts("submissionExerciseByUser.files[*].downloadUrl")).singleElement().asString().startsWith("public:save/submissions/$file/")
        lecturer.run("""mutation { deleteExerciseFile(fileId: "$file", assessmentId: "$exercise") { id } }""").id("deleteExerciseFile.id")
        assertThat(stored()).isEmpty()
    }

    @Test
    fun `a grade reports progress per task`() {
        val exercise = createExercise()
        val first = createTask(exercise, 1, maxScore = 10)
        val solution = createSolution(exercise)
        val second = createTask(exercise, 2, maxScore = 30) // added after the student handed in
        assertThat(student.errorOf(grade(solution, "passed"))).isEqualTo("NO_ACCESS")
        assertThat(outsider.errorOf(grade(solution, "passed"))).isEqualTo("NO_ACCESS")
        assertThat(lecturer.errorOf(grade(solution, "passed", first to -1))).isEqualTo("InvalidInputException")

        lecturer.run(grade(solution, "pending", first to 5)).text("updateResult.status")
        assertThat(events.of<ContentProgressedEvent>()).isEmpty()
        val result = lecturer.run(grade(solution, "passed", first to 12, second to 15, UUID.randomUUID() to 3))
        assertThat(result.ids("updateResult.results[*].itemId")).containsExactly(first, second)
        val expected = ContentProgressedEvent(
            student.id, exercise, success = true, correctness = 27.0 / 40,
            responses = listOf(ContentProgressedEvent.Response(first, 1f), ContentProgressedEvent.Response(second, 0.5f)),
            contentType = ContentProgressedEvent.ContentType.SUBMISSION,
        )
        assertThat(events.of<ContentProgressedEvent>().single()).usingRecursiveComparison().ignoringFields("eventId").isEqualTo(expected)
        assertThat(events.of<SubmissionCompletedEvent>()).containsExactly(SubmissionCompletedEvent(student.id, exercise))
    }

    @Test
    fun `goes with its content or course, files included`() {
        val exercises = List(3) { createExercise() }
        exercises.forEach { exercise ->
            val task = createTask(exercise)
            val solution = createSolution(exercise)
            val file = student.run(addFile(exercise, solution))
            storage.upload(file.text("createSolutionFile.uploadUrl"))
            student.run(confirm(file.id("createSolutionFile.id"))).text("confirmSubmissionFileUpload.uploaded")
            lecturer.run(grade(solution, "failed", task to 1)).text("updateResult.status")
            storage.upload(lecturer.run("""mutation { createExerciseFile(name: "sheet.pdf", assessmentId: "$exercise", fileSize: 10) { uploadUrl } }""").text("createExerciseFile.uploadUrl"))
        }
        jdbc.update("update media.pending_upload set next_check_at = now()")
        uploads.checkPending()
        repeat(2) { publisher.publish(ContentChangeEvent(listOf(exercises[0]), CrudOperation.DELETE)) }
        allEventsHandled()
        assertThat(stored()).hasSize(4)
        // what the deletion of a course causes: listeners run at the same time
        repeat(4) {
            publisher.publish(ContentChangeEvent(exercises, CrudOperation.DELETE))
            publisher.publish(CourseChangeEvent(course, CrudOperation.DELETE))
        }
        allEventsHandled()
        assertThat(stored()).isEmpty()
        assertThat(count("submission_exercise") + count("submission_solution") + count("submission_file") + count("submission_score")).isZero()
    }

    // --- what students hear ---

    private fun grades() = events.of<NotificationEvent>().filter { it.serverSource == ServerSource.GRADE }.toList()

    private fun named(exercise: UUID) = exercise.also {
        every { contents.contentsByIds(listOf(exercise)) } returns listOf(mockk<Content> { every { metadata.name } returns "Heaps" })
    }

    @Test
    fun `students hear of a grade and of a change, never of a draft`() {
        val exercise = named(createExercise())
        val task = createTask(exercise)
        val solution = createSolution(exercise)
        fun publish(status: String, score: Int) = tutor.run(grade(solution, status, task to score)).text("updateResult.status")
        publish("pending", 3)
        assertThat(grades()).isEmpty()
        repeat(2) { publish("passed", 4) }
        with(grades().single()) {
            assertThat(title).isEqualTo("Graded: Heaps")
            assertThat(link).isEqualTo("/courses/$course/submissions/$exercise")
            assertThat(message).isEmpty()
            assertThat(listOf(courseId, objectId)).containsExactly(course, exercise)
        }
        publish("passed", 5)
        publish("failed", 5)
        assertThat(grades().map { it.title }).containsExactly("Graded: Heaps", "Points changed: Heaps", "Points changed: Heaps")
        assertThat(grades().map { it.userIds }).containsOnly(listOf(student.id))

        assertThat(events.of<NotificationsWithdrawnEvent>()).isEmpty()
        repeat(2) { publish("pending", 5) }
        assertThat(events.of<NotificationsWithdrawnEvent>().map { it.objectIds to it.userIds }).containsExactly(listOf(exercise) to listOf(student.id))
        publish("passed", 5)
        assertThat(grades().last().title).isEqualTo("Graded: Heaps")
        assertThat(grades()).hasSize(4)
    }

    @Test
    fun `only the hand-in that students see on the page counts`() {
        val exercise = named(createExercise())
        val task = createTask(exercise)
        val (old, new) = List(2) { createSolution(exercise) }
        tutor.run(grade(old, "passed", task to 9)).text("updateResult.status")
        tutor.run(grade(old, "pending")).text("updateResult.status")
        assertThat(grades()).isEmpty()
        assertThat(events.of<NotificationsWithdrawnEvent>()).isEmpty()
        tutor.run(grade(new, "passed", task to 9)).text("updateResult.status")
        assertThat(grades()).hasSize(1)
    }

    @Test
    fun `whoever had points for a removed task hears of it`() {
        val exercise = named(createExercise())
        val (removed, kept) = createTask(exercise, 1) to createTask(exercise, 2)
        for ((user, points) in listOf(student to 3, classmate to 0)) {
            lecturer.run(grade(createSolution(exercise, user), "passed", removed to points, kept to 1)).text("updateResult.status")
        }
        lecturer.run("""mutation { mutateSubmission(assessmentId: "$exercise") { removeTask(itemId: "$removed") { tasks { itemId } } } }""")
            .ids("mutateSubmission.removeTask.tasks[*].itemId")
        assertThat(grades().drop(2).map { it.title to it.userIds }).containsExactly("Points changed: Heaps" to listOf(student.id))
    }

    @Test
    fun `a grade can be read with its tasks, even if the content was locked again`() {
        val exercise = named(createExercise())
        val task = createTask(exercise)
        val solution = createSolution(exercise)
        locked += exercise
        assertThat(student.run(forStudent(exercise)).ids("submissionExerciseByUser.tasks[*].itemId")).isEmpty()
        tutor.run(grade(solution, "passed", task to 9)).text("updateResult.status")
        assertThat(student.run(forStudent(exercise)).ids("submissionExerciseByUser.tasks[*].itemId")).containsExactly(task)
        assertThat(classmate.run(forStudent(exercise)).ids("submissionExerciseByUser.tasks[*].itemId")).isEmpty()
    }
}
