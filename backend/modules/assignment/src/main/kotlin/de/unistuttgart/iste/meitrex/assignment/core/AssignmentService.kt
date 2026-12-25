package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.assignment.AssignmentApi
import de.unistuttgart.iste.meitrex.contracts.assignment.CodeGrading
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentType
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssignmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateSubexerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.Exercise
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.Subexercise
import de.unistuttgart.iste.meitrex.generated.dto.UpdateAssignmentInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateSubexerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.persistence.findAllInOrder
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID
import kotlin.math.abs

@Service
@Transactional
class AssignmentService(
    private val assignments: AssignmentRepository,
    private val gradings: GradingRecorder,
    private val contents: ContentApi,
    private val items: AssessmentItems,
    private val courses: CourseApi,
    private val events: DomainEvents,
    private val entityManager: EntityManager,
) : AssignmentApi {

    // --- reading ---

    /**
     * Null where the assignment does not exist or the user has no access. Of a locked one, students get only what the course
     * page shows of it. Who has a result may see what it is about, because a tutor can grade work on paper at any time.
     */
    @Transactional(readOnly = true)
    fun visibleAssignments(ids: List<UUID>, user: LoggedInUser): List<Assignment?> {
        val found = assignments.findAllInOrder(ids).map { assignment -> assignment?.takeIf { user.hasAccessToCourse(it.courseId) } }
        val ofStudent = found.filterNotNull().filter { !user.hasAccessToCourse(it.courseId, UserRoleInCourse.TUTOR) }
        val available = if (ofStudent.isEmpty()) emptySet() else contents.contentIdsAvailableTo(user.id, ofStudent.map { it.courseId }.distinct()).toSet()
        val locked = ofStudent.filter { it.assessmentId !in available }.associateBy { it.assessmentId }
        val graded = gradings.completedBy(user.id, locked)
        return found.map { if (it != null && it.assessmentId in locked && it.assessmentId !in graded) it.toLockedDto() else it?.toDto() }
    }

    @Transactional(readOnly = true)
    override fun assignment(assessmentId: UUID): Assignment? = assignments.findById(assessmentId).orElse(null)?.toDto()

    // --- creating ---

    /** Creates the assessment in the content module and the assignment, or neither. */
    fun createAssessment(assessmentInput: CreateAssessmentInput, input: CreateAssignmentInput, user: LoggedInUser): AssignmentAssessment {
        val courseId = courses.courseIdOfChapter(assessmentInput.metadata.chapterId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        if (assessmentInput.metadata.type != ContentType.ASSIGNMENT) throw InvalidInputException("The content type must be ASSIGNMENT.")
        if (input.assignmentType == AssignmentType.CODE_ASSIGNMENT) {
            throw InvalidInputException("Code assignments are programming exercises. Create them with createProgrammingAssessment.")
        }

        val parts = input.exercises.orEmpty()
        val partItems = if (parts.isEmpty()) emptyList() else assessmentInput.items.orEmpty()
        if (partItems.size > parts.sumOf { 1 + it.subexercises.size }) throw InvalidInputException("There are more items than exercises.")
        // items of exercises are added one by one, so that each exercise is linked to its own
        var assessment = contents.createAssessment(courseId, if (parts.isEmpty()) assessmentInput else assessmentInput.copy(items = null)) as AssignmentAssessment
        val unused = partItems.iterator()
        val created = mutableListOf<Item>()
        val assignment = exerciseSheet(courseId, assessment.id, input) { _, item ->
            val next = if (item == null && unused.hasNext()) contents.addItem(assessment.id, unused.next()) else items.create(assessment.id, item)
            next.also { created += it }.id
        }
        if (parts.isNotEmpty()) assessment = assessment.copy(items = created)
        entityManager.persist(assignment)

        publishContent(assignment)
        events.publish(
            NotificationEvent(
                courseId = courseId,
                userIds = emptyList(),
                serverSource = ServerSource.COURSE,
                title = "New ${if (input.assignmentType == AssignmentType.PHYSICAL_TEST) "test" else "exercise sheet"}: ${assessmentInput.metadata.name}",
                link = "/courses/$courseId/assignment/${assessment.id}",
                message = "",
            ),
        )
        return assessment
    }

    private fun exerciseSheet(
        courseId: UUID,
        assessmentId: UUID,
        input: CreateAssignmentInput,
        itemFor: (UUID, ItemInput?) -> UUID,
    ): AssignmentEntity {
        val parts = input.exercises.orEmpty()
        parts.forEach { checkSum(it.totalExerciseCredits, it.subexercises.map { sub -> sub.totalSubexerciseCredits }, SUBEXERCISE_SUM) }
        val sum = parts.sumOf { it.totalExerciseCredits }
        val total = input.totalCredits ?: sum
        checkSum(total, parts.map { it.totalExerciseCredits }, "The points of the exercises do not add up to the total points.")
        return AssignmentEntity(
            assessmentId, courseId, input.assignmentType,
            totalCredits = total,
            requiredPercentage = input.requiredPercentage,
            date = input.date,
            description = input.description,
        ).also { it.exercises += parts.map { part -> part.toEntity(itemFor) } }
    }

    override fun createCodeAssignment(courseId: UUID, assessmentId: UUID, totalCredits: Double, requiredPercentage: Double?): Assignment {
        checkTotalCredits(totalCredits)
        val assignment = AssignmentEntity(
            assessmentId, courseId, AssignmentType.CODE_ASSIGNMENT,
            totalCredits = totalCredits,
            requiredPercentage = requiredPercentage,
        )
        entityManager.persist(assignment)
        return assignment.toDto()
    }

    // --- changing ---

    fun update(assessmentId: UUID, input: UpdateAssignmentInput, user: LoggedInUser): Assignment {
        val assignment = assignments.lock(assessmentId) ?: throw MeitrexNotFoundException("Assignment", assessmentId)
        user.requireAccessToCourse(assignment.courseId, UserRoleInCourse.ADMINISTRATOR)
        if (assignment.isCode && listOfNotNull(input.date, input.description, input.totalCredits).isNotEmpty()) {
            throw InvalidInputException("Change date, description and points of a programming exercise in the exercise itself.")
        }
        gradings.reportingChanges(assignment) {
            input.requiredPercentage?.let { assignment.requiredPercentage = it }
            input.totalCredits?.let { assignment.changeTotalCredits(it) }
        }
        input.date?.let { assignment.date = it }
        input.description?.let { assignment.description = it.ifBlank { null } }
        publishContent(assignment)
        return assignment.toDto()
    }

    private fun AssignmentEntity.changeTotalCredits(total: Double) {
        if (equal(total, totalCredits)) return
        if (exercises.isNotEmpty()) throw InvalidInputException("The total points are the sum of the exercises. Change those.")
        checkTotalCredits(total)
        val given = gradings.highestCredits(assessmentId)
        if (given != null && total < given) throw InvalidInputException("A student already has $given points, so the total cannot be lower.")
        totalCredits = total
    }

    override fun changeCodeCredits(assessmentId: UUID, totalCredits: Double) {
        checkTotalCredits(totalCredits)
        val assignment = assignments.lock(assessmentId) ?: throw MeitrexNotFoundException("Assignment", assessmentId)
        require(assignment.isCode) { "$assessmentId is not a code assignment" }
        assignment.totalCredits = totalCredits
    }

    @Transactional(readOnly = true)
    fun requireAdministrator(assessmentId: UUID, user: LoggedInUser) =
        user.requireAccessToCourse(assignments.getOrThrow(assessmentId).courseId, UserRoleInCourse.ADMINISTRATOR)

    fun createExercise(assessmentId: UUID, input: CreateExerciseInput): Exercise = changeExercises(assessmentId) { assignment ->
        checkSum(input.totalExerciseCredits, input.subexercises.map { it.totalSubexerciseCredits }, SUBEXERCISE_SUM)
        input.toEntity(assignment.itemFinder()::find).also { assignment.exercises += it }
    }.toDto()

    fun updateExercise(assessmentId: UUID, input: UpdateExerciseInput): Exercise = changeExercises(assessmentId) { assignment ->
        checkSum(input.totalExerciseCredits, input.subexercises.map { it.totalSubexerciseCredits }, SUBEXERCISE_SUM)
        val exercise = assignment.exercise(input.itemId)
        val existing = exercise.subexercises.associateBy { it.itemId }
        val wanted = input.subexercises.map { it.itemId }.toSet()
        items.update(assessmentId, exercise.itemId, input.item)
        val finder = assignment.itemFinder()
        exercise.totalCredits = input.totalExerciseCredits
        exercise.number = input.number
        val changed = input.subexercises.map { sub ->
            existing[sub.itemId]?.apply {
                items.update(assessmentId, itemId, sub.item)
                totalCredits = sub.totalSubexerciseCredits
                number = sub.number
            } ?: sub.toEntity(finder::find)
        }
        exercise.subexercises.clear()
        exercise.subexercises += changed
        itemsDeleted(existing.keys - wanted)
        exercise
    }.toDto()

    fun deleteExercise(assessmentId: UUID, itemId: UUID): UUID = changeExercises(assessmentId) { assignment ->
        val exercise = assignment.exercise(itemId)
        assignment.exercises -= exercise
        itemsDeleted(listOf(itemId) + exercise.subexercises.map { it.itemId })
        itemId
    }

    fun createSubexercise(assessmentId: UUID, input: CreateSubexerciseInput): Subexercise = changeExercises(assessmentId) { assignment ->
        val exercise = assignment.exercise(input.parentExerciseId)
        input.toEntity(assignment.itemFinder()::find).also {
            exercise.subexercises += it
            exercise.sumUp()
        }
    }.toDto()

    fun updateSubexercise(assessmentId: UUID, input: UpdateSubexerciseInput): Subexercise = changeExercises(assessmentId) { assignment ->
        val (exercise, subexercise) = assignment.subexercise(input.itemId)
        items.update(assessmentId, subexercise.itemId, input.item)
        subexercise.totalCredits = input.totalSubexerciseCredits
        subexercise.number = input.number
        exercise.sumUp()
        subexercise
    }.toDto()

    fun deleteSubexercise(assessmentId: UUID, itemId: UUID): UUID = changeExercises(assessmentId) { assignment ->
        val (exercise, subexercise) = assignment.subexercise(itemId)
        exercise.subexercises -= subexercise
        exercise.sumUp()
        itemsDeleted(listOf(itemId))
        itemId
    }

    fun reorderExercises(assessmentId: UUID, itemIds: List<UUID>): Assignment = changeExercises(assessmentId) { assignment ->
        assignment.exercises.arrange(itemIds, "The list must contain every exercise of the assignment exactly once.")
        assignment
    }.toDto()

    fun reorderSubexercises(assessmentId: UUID, exerciseId: UUID, itemIds: List<UUID>): Exercise = changeExercises(assessmentId) { assignment ->
        assignment.exercise(exerciseId).also {
            it.subexercises.arrange(itemIds, "The list must contain every subexercise of the exercise exactly once.")
        }
    }.toDto()

    private fun <T : WithId<UUID>> MutableList<T>.arrange(ids: List<UUID>, message: String) {
        if (ids.size != size || ids.toSet() != map { it.id }.toSet()) throw InvalidInputException(message)
        sortBy { ids.indexOf(it.id) }
    }

    fun deleteAll(assessmentIds: List<UUID>) = assignments.deleteByIds(assessmentIds)

    // --- results ---

    override fun upsertCodeGrading(grading: CodeGrading) {
        val assignment = assignments.getOrThrow(grading.assessmentId)
        require(assignment.isCode) { "${grading.assessmentId} is not a code assignment" }
        gradings.lock(grading.assessmentId, setOf(grading.studentId)).getValue(grading.studentId).apply {
            achievedCredits = grading.achievedCredits
            date = grading.date
        }
    }

    // --- helpers ---

    /** Runs [change] and sums up the credits afterwards. Nested mutations of one request run side by side, hence the lock. */
    private fun <T> changeExercises(assessmentId: UUID, change: (AssignmentEntity) -> T): T {
        val assignment = assignments.lock(assessmentId) ?: throw MeitrexNotFoundException("Assignment", assessmentId)
        if (assignment.isCode) throw InvalidInputException("Code assignments have no exercises.")
        return gradings.reportingChanges(assignment) {
            change(assignment).also { assignment.totalCredits = assignment.exercises.map { it.totalCredits }.credits() }
        }
    }

    private fun AssignmentExerciseEntity.sumUp() {
        totalCredits = subexercises.map { it.totalCredits }.credits()
    }

    private fun AssignmentEntity.exercise(itemId: UUID) =
        exercises.find { it.itemId == itemId } ?: throw MeitrexNotFoundException("Exercise", itemId)

    private fun AssignmentEntity.subexercise(itemId: UUID) =
        exercises.firstNotNullOfOrNull { exercise -> exercise.subexercises.find { it.itemId == itemId }?.let { exercise to it } }
            ?: throw MeitrexNotFoundException("Subexercise", itemId)

    private fun AssignmentEntity.itemFinder() =
        items.finder(assessmentId, exercises.flatMap { exercise -> exercise.subexercises.map { it.itemId } + exercise.itemId })

    private fun itemsDeleted(ids: Collection<UUID>) = ids.forEach { events.publish(ItemChangeEvent(it, CrudOperation.DELETE)) }

    private fun checkTotalCredits(total: Double) {
        if (!(total > 0 && total <= MAX_CREDITS)) throw InvalidInputException("The points must be more than 0 and at most ${MAX_CREDITS.toInt()}.")
    }

    /** Without parts there is nothing to add up. */
    private fun checkSum(total: Double, parts: List<Double>, message: String) {
        if (parts.isNotEmpty() && !equal(total, parts.sum())) throw InvalidInputException(message)
    }

    private fun publishContent(assignment: AssignmentEntity) {
        // the programming module publishes the text of its own exercises
        if (assignment.isCode) return
        val text = buildList {
            add("Task: Solve the assignment.")
            add("Total points: ${assignment.totalCredits}")
            add("Required Percentage: ${assignment.passingShare}")
            assignment.date?.let { add("Due Date: $it") }
            assignment.description?.let { add("Description: ${plainText(it)}") }
        }.joinToString("\n")
        events.publish(
            AssessmentContentMutatedEvent(
                assignment.courseId, assignment.assessmentId, AssessmentType.ASSIGNMENT,
                listOf(AssessmentContentMutatedEvent.TaskInformation(assignment.assessmentId, text)),
            ),
        )
    }

    private companion object {
        const val MAX_CREDITS = 1_000_000.0
        const val SUBEXERCISE_SUM = "The points of the subexercises do not add up to the points of the exercise."
    }
}

/** Good enough for a search index; not a sanitizer. */
fun plainText(html: String): String = html.replace(Regex("<[^>]*>"), " ").replace(Regex("[ \\t]+"), " ").trim()

/** Clients add up credits themselves. */
fun equal(a: Double, b: Double) = abs(a - b) <= 0.01
