package de.unistuttgart.iste.meitrex.media.submission

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.GradeNotifications
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationsWithdrawnEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.SubmissionCompletedEvent
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.File
import de.unistuttgart.iste.meitrex.generated.dto.InputResult
import de.unistuttgart.iste.meitrex.generated.dto.InputSubmissionExercise
import de.unistuttgart.iste.meitrex.generated.dto.InputTask
import de.unistuttgart.iste.meitrex.generated.dto.InputTaskWithoutItem
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.Result
import de.unistuttgart.iste.meitrex.generated.dto.Status
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionAssessment
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionExercise
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionSolution
import de.unistuttgart.iste.meitrex.generated.dto.Task
import de.unistuttgart.iste.meitrex.generated.dto.TaskOutput
import de.unistuttgart.iste.meitrex.generated.dto.TaskResult
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.media.upload.UploadPolicy
import de.unistuttgart.iste.meitrex.media.upload.UploadedFile
import de.unistuttgart.iste.meitrex.media.upload.cleanFileName
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

/** Every function checks what the user may do, always against the course the exercise really belongs to. */
@Service
@Transactional
class SubmissionService(
    private val exercises: SubmissionExerciseRepository,
    private val solutions: SolutionRepository,
    private val fileRepository: SubmissionFileRepository,
    private val files: SubmissionFiles,
    private val policy: UploadPolicy,
    private val settings: SettingsService,
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val events: DomainEvents,
) {
    // --- lecturers: administrators change exercises, tutors may grade ---

    fun create(assessmentInput: CreateAssessmentInput, input: InputSubmissionExercise, user: LoggedInUser): SubmissionAssessment {
        if (assessmentInput.metadata.type != ContentType.SUBMISSION) {
            throw InvalidInputException("A submission assessment must have the type SUBMISSION.")
        }
        val courseId = courses.courseIdOfChapter(assessmentInput.metadata.chapterId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        val assessment = contents.createAssessment(courseId, assessmentInput) as SubmissionAssessment
        exercises.save(SubmissionExerciseEntity(assessment.id, courseId, input.endDate))
        events.publish(
            NotificationEvent(
                courseId = courseId,
                userIds = emptyList(),
                serverSource = ServerSource.MEDIA,
                title = "New submission: ${assessmentInput.metadata.name}",
                link = "/courses/$courseId/submissions/${assessment.id}",
                message = "",
            ),
        )
        return assessment
    }

    /** For contents the user has already been given. */
    @Transactional(readOnly = true)
    fun dueDates(assessmentIds: List<UUID>): Map<UUID, OffsetDateTime> = exercises.findAllById(assessmentIds).associate { it.id to it.endDate }

    @Transactional(readOnly = true)
    fun forGraders(assessmentId: UUID, user: LoggedInUser): SubmissionExercise {
        val exercise = exercises.getOrThrow(assessmentId)
        user.requireAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)
        return exercise.toDto(exercise.solutions)
    }

    @Transactional(readOnly = true)
    fun requireManage(assessmentId: UUID, user: LoggedInUser) {
        managed(assessmentId, user)
    }

    fun setEndDate(assessmentId: UUID, endDate: OffsetDateTime, user: LoggedInUser): SubmissionExercise {
        val exercise = managed(assessmentId, user)
        exercise.endDate = endDate
        return exercise.toDto(exercise.solutions)
    }

    fun addTask(assessmentId: UUID, input: InputTaskWithoutItem, item: CreateItemInput, user: LoggedInUser): TaskOutput {
        val exercise = managed(assessmentId, user)
        exercise.checkTask(null, input.name, input.number, input.maxScore)
        val task = TaskEntity(contents.addItem(assessmentId, item).id, exercise, input.name, input.number, input.maxScore)
        exercise.tasks += task
        return exercise.toOutput(task)
    }

    fun updateTask(assessmentId: UUID, input: InputTask, item: ItemInput, user: LoggedInUser): TaskOutput {
        val exercise = managed(assessmentId, user)
        val task = exercise.tasks.find { it.id == input.itemId } ?: throw MeitrexNotFoundException("Task", input.itemId)
        if (item.id != null && item.id != task.id) throw InvalidInputException("The item does not belong to the task.")
        exercise.checkTask(task.id, input.name, input.number, input.maxScore)
        contents.updateItem(assessmentId, item.copy(id = task.id))
        task.name = input.name
        task.number = input.number
        task.maxScore = input.maxScore
        return exercise.toOutput(task)
    }

    private fun SubmissionExerciseEntity.checkTask(itemId: UUID?, name: String, number: Int, maxScore: Int) {
        if (name.isBlank()) throw InvalidInputException("The name of the task must not be empty.")
        if (maxScore < 0) throw InvalidInputException("The points of a task must not be negative.")
        if (tasks.any { it.number == number && it.id != itemId }) throw InvalidInputException("Task with number $number already exists")
    }

    private fun SubmissionExerciseEntity.toOutput(modified: TaskEntity) =
        TaskOutput(assessmentId = id, tasks = tasks.sortedBy { it.number }.map { it.toDto() }, modifiedTask = modified.toDto())

    fun removeTask(assessmentId: UUID, itemId: UUID, user: LoggedInUser): SubmissionExercise {
        val exercise = managed(assessmentId, user)
        if (!exercise.tasks.removeIf { it.id == itemId }) throw MeitrexNotFoundException("Task", itemId)
        val graded = exercise.solutions.filter { it.status != Status.pending && (it.scores[itemId] ?: 0) > 0 && it.isNewest() }.map { it.userId }
        if (graded.isNotEmpty()) events.publish(gradeNotifications(exercise).changed(graded.distinct()))
        events.publish(ItemChangeEvent(itemId, CrudOperation.DELETE))
        return exercise.toDto(exercise.solutions)
    }

    fun addExerciseFile(assessmentId: UUID, name: String, size: Long, user: LoggedInUser): File {
        val exercise = managed(assessmentId, user)
        policy.requireAcceptable(policy.problemWithMaterial(UploadedFile(checkedName(name), size)), size)
        return files.add(SubmissionFileEntity(checkedName(name), user.id, size, exercise = exercise))
    }

    fun deleteExerciseFile(assessmentId: UUID, fileId: UUID, user: LoggedInUser): File {
        val file = managed(assessmentId, user).files.find { it.id == fileId } ?: throw MeitrexNotFoundException("File", fileId)
        return files.delete(file)
    }

    /** A result that stays pending is a draft: nobody hears of it. */
    fun grade(input: InputResult, user: LoggedInUser): Result {
        val solution = solutions.lockById(input.id) ?: throw MeitrexNotFoundException("Solution", input.id)
        val exercise = solution.exercise
        user.requireAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)
        if (input.results.any { (it.score ?: 0) < 0 }) throw InvalidInputException("Points must not be negative.")
        val taskIds = exercise.tasks.map { it.id }.toSet()
        val before = solution.scores.toMap()
        input.results.filter { it.itemId in taskIds }.forEach { result ->
            val score = result.score
            if (score == null) solution.scores.remove(result.itemId) else solution.scores[result.itemId] = score
        }
        val isFirstResult = solution.status == Status.pending
        val isOtherResult = isFirstResult || solution.status != input.status || solution.scores != before
        solution.status = input.status
        if (input.status != Status.pending) {
            // until the first result the student can exchange files, also while the tutor reads them
            val arrived = solution.files.filter { it.objectKey != null }.map { it.id!! }.toSet()
            if (isFirstResult && input.fileIds != null && input.fileIds!!.toSet() != arrived) {
                throw InvalidInputException("The student has changed the files since you opened them. Look at them again, then publish the result.", "FILES_CHANGED")
            }
            val missing = exercise.tasks.filter { it.id !in solution.scores }.sortedBy { it.number }
            if (missing.isNotEmpty()) {
                throw InvalidInputException("Points are missing for: ${missing.joinToString { "${it.number}. ${it.name}" }}", "SCORES_MISSING")
            }
            publishResult(solution)
        }
        // the page of the student shows the newest hand-in
        if (solution.isNewest()) {
            val student = listOf(solution.userId)
            if (input.status == Status.pending) {
                if (!isFirstResult) events.publish(NotificationsWithdrawnEvent(listOf(exercise.id), student))
            } else if (isOtherResult) {
                events.publish(gradeNotifications(exercise).run { if (isFirstResult) graded(student) else changed(student) })
            }
        }
        return solution.toResult()
    }

    private fun SolutionEntity.isNewest() = exercise.solutions.last { it.userId == userId } == this

    private fun gradeNotifications(exercise: SubmissionExerciseEntity) = GradeNotifications(
        exercise.courseId, exercise.id, contents.contentsByIds(listOf(exercise.id)).firstOrNull()?.metadata?.name ?: "Submission",
        "/courses/${exercise.courseId}/submissions/${exercise.id}",
    )

    private fun publishResult(solution: SolutionEntity) {
        val tasks = solution.exercise.tasks
        fun share(score: Int, maximum: Int) = if (maximum == 0) 1.0 else (score.toDouble() / maximum).coerceIn(0.0, 1.0)
        events.publish(
            ContentProgressedEvent(
                userId = solution.userId,
                contentId = solution.exercise.id,
                success = solution.status == Status.passed,
                correctness = if (tasks.isEmpty()) (if (solution.status == Status.passed) 1.0 else 0.0)
                else share(tasks.sumOf { solution.scores.getValue(it.id) }, tasks.sumOf { it.maxScore }),
                responses = tasks.map { ContentProgressedEvent.Response(it.id, share(solution.scores.getValue(it.id), it.maxScore).toFloat()) },
                contentType = ContentProgressedEvent.ContentType.SUBMISSION,
            ),
        )
        events.publish(SubmissionCompletedEvent(solution.userId, solution.exercise.id))
    }

    // --- students ---

    @Transactional(readOnly = true)
    fun forStudent(assessmentId: UUID, user: LoggedInUser): SubmissionExercise {
        val exercise = exercises.getOrThrow(assessmentId)
        user.requireAccessToCourse(exercise.courseId)
        val own = exercise.solutions.filter { it.userId == user.id }
        val dto = exercise.toDto(own, drafts = false)
        // who has a result may still read what it is about, even if the content was locked again
        return if (user.mayWorkOn(exercise) || own.any { it.status != Status.pending }) dto else dto.copy(files = emptyList(), tasks = emptyList())
    }

    private fun LoggedInUser.mayWorkOn(exercise: SubmissionExerciseEntity) =
        hasAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR) || contents.isAvailableToBeWorkedOn(exercise.id, id)

    fun addSolution(assessmentId: UUID, user: LoggedInUser): SubmissionSolution {
        val exercise = exercises.getOrThrow(assessmentId)
        user.requireAccessToCourse(exercise.courseId)
        if (!user.mayWorkOn(exercise)) throw InvalidInputException("This content is not open yet.", "NOT_AVAILABLE")
        exercise.requireOpen()
        solutions.lockHandIn("media.hand-in ${exercise.id} ${user.id}")
        if (settings.isReached(MediaSettings.SUBMISSION_MAX_HAND_INS, solutions.countByExerciseIdAndUserId(exercise.id, user.id).toLong(), exercise.courseId)) {
            val most = settings.get(MediaSettings.SUBMISSION_MAX_HAND_INS, exercise.courseId)
            throw InvalidInputException("You can start at most $most hand-ins for one exercise. Use your last one.", "LIMIT_REACHED")
        }
        return solutions.save(SolutionEntity(exercise, user)).toDto(drafts = false)
    }

    fun addSolutionFile(assessmentId: UUID, solutionId: UUID, name: String, size: Long, user: LoggedInUser): File {
        val solution = changeableSolution(solutionId, user)
        val exercise = solution.exercise
        if (exercise.id != assessmentId) throw MeitrexNotFoundException("Solution", solutionId)
        exercise.requireOpen()
        policy.requireAcceptable(policy.problemWithSubmission(exercise.courseId, UploadedFile(checkedName(name), size)), size)
        requireRoomFor(solution, size)
        solution.submissionDate = OffsetDateTime.now()
        return files.add(SubmissionFileEntity(checkedName(name), user.id, size, solution = solution))
    }

    /** One student must not be able to fill the store for everybody. Counts what was announced, whether it has arrived or not. */
    private fun requireRoomFor(solution: SolutionEntity, size: Long) {
        val exercise = solution.exercise
        solutions.lockHandIn("media.hand-in ${exercise.id} ${solution.userId}")
        if (settings.isReached(MediaSettings.SUBMISSION_MAX_FILES, solution.files.size.toLong(), exercise.courseId)) {
            val most = settings.get(MediaSettings.SUBMISSION_MAX_FILES, exercise.courseId)
            throw InvalidInputException("A hand-in can have at most $most files. Delete one you no longer need first.", "LIMIT_REACHED")
        }
        val limit = policy.submissionTotalMb(exercise.courseId)
        if (fileRepository.sizeOfHandIns(exercise.id, solution.userId) + size > limit * 1024L * 1024) {
            throw InvalidInputException("Your files for this exercise would be larger than $limit MB together. Delete one you no longer need first.", "LIMIT_REACHED")
        }
        if (files.hasTooManyUploads(solution.userId)) {
            throw InvalidInputException("You have started very many uploads. Please try again in a quarter of an hour.", "LIMIT_REACHED")
        }
    }

    fun deleteSolutionFile(solutionId: UUID, fileId: UUID, user: LoggedInUser): File {
        val solution = changeableSolution(solutionId, user)
        solution.exercise.requireOpen()
        return files.delete(solution.files.find { it.id == fileId } ?: throw MeitrexNotFoundException("File", fileId))
    }

    /** What was graded must stay what the tutor has seen. Locked, because somebody may be grading right now. */
    private fun changeableSolution(id: UUID, user: LoggedInUser): SolutionEntity {
        solutions.lockById(id)
        return ownSolution(id, user).also { if (it.status != Status.pending) throw alreadyGraded() }
    }

    private fun ownSolution(id: UUID, user: LoggedInUser): SolutionEntity {
        val solution = solutions.getOrThrow(id)
        user.requireAccessToCourse(solution.exercise.courseId)
        if (solution.userId != user.id) throw MeitrexNotFoundException("Solution", id)
        return solution
    }

    private fun SubmissionExerciseEntity.requireOpen() {
        if (isOver) throw tooLate()
    }

    // --- both ---

    @Transactional(readOnly = true)
    fun requireUploader(fileId: UUID, user: LoggedInUser) {
        val file = fileRepository.getOrThrow(fileId)
        file.solution?.let { ownSolution(it.id!!, user) }
        file.exercise?.let { user.requireAccessToCourse(it.courseId, UserRoleInCourse.ADMINISTRATOR) }
    }

    @Transactional(readOnly = true)
    fun file(fileId: UUID): File = files.toDto(fileRepository.getOrThrow(fileId))

    /** Deletes the exercises with these ids or of this course. Does nothing if they are gone already. */
    fun deleteAll(ids: Collection<UUID>, courseId: UUID? = null) {
        val found = exercises.lockIds(ids, courseId)
        if (found.isEmpty()) return
        solutions.lockIdsOfExercises(found) // before their files, see SubmissionFiles.lock
        files.dispose(fileRepository.findIdsByExercises(found))
        exercises.deleteAllCascading(found)
    }

    /** Deletes what the user handed in, in one course or everywhere. What they provided for others stays, without their id. */
    fun forgetUser(userId: UUID, courseId: UUID?) {
        fileRepository.handOverExerciseFiles(userId, DELETED_USER, courseId)
        if (courseId == null) files.forgetUploader(userId)
        val attempted = exercises.keepIdsSolvedBy(userId, courseId).ifEmpty { return }
        val found = solutions.lockIds(userId, attempted).ifEmpty { return }
        val handedIn = fileRepository.findIdsBySolutions(found)
        files.forgetUploader(userId, handedIn)
        files.dispose(handedIn)
        solutions.deleteAllCascading(found)
    }

    private fun managed(assessmentId: UUID, user: LoggedInUser): SubmissionExerciseEntity {
        val exercise = exercises.getOrThrow(assessmentId)
        user.requireAccessToCourse(exercise.courseId, UserRoleInCourse.ADMINISTRATOR)
        return exercise
    }

    private fun checkedName(name: String): String {
        val clean = cleanFileName(name)
        if (clean.length !in 1..255) throw InvalidInputException("A file name must have 1 to 255 characters.")
        return clean
    }

    private fun SubmissionExerciseEntity.toDto(visible: List<SolutionEntity>, drafts: Boolean = true) = SubmissionExercise(
        assessmentId = id,
        courseId = courseId,
        endDate = endDate,
        files = files.map(this@SubmissionService.files::toDto),
        solutions = visible.map { it.toDto(drafts) },
        tasks = tasks.sortedBy { it.number }.map { it.toDto() },
    )

    private fun TaskEntity.toDto() = Task(name = name, itemId = id, maxScore = maxScore, number = number)

    /** [drafts]: whether to show points that are not final yet. */
    private fun SolutionEntity.toDto(drafts: Boolean) = SubmissionSolution(
        id = id,
        userId = userId,
        userName = userName,
        firstName = firstName,
        lastName = lastName,
        submissionDate = submissionDate,
        files = files.map(this@SubmissionService.files::toDto),
        result = if (drafts || status != Status.pending) toResult() else Result(id, status, emptyList()),
    )

    /** A solution has one result, under the same id. */
    private fun SolutionEntity.toResult() = Result(id, status, exercise.tasks.sortedBy { it.number }.map { TaskResult(it.id, scores[it.id]) })
}
