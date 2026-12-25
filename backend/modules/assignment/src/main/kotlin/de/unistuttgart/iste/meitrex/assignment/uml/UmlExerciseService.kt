package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.UML_AUTO_EVALUATION
import de.unistuttgart.iste.meitrex.assignment.core.plainText
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateUmlExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UmlDiagram
import de.unistuttgart.iste.meitrex.generated.dto.UmlDiagramInput
import de.unistuttgart.iste.meitrex.generated.dto.UmlEvaluationStatus
import de.unistuttgart.iste.meitrex.generated.dto.UmlFeedback
import de.unistuttgart.iste.meitrex.generated.dto.UmlStudentSolution
import de.unistuttgart.iste.meitrex.generated.dto.UmlStudentSubmission
import de.unistuttgart.iste.meitrex.generated.dto.UpdateUmlExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.error.NoAccessToCourseException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

/** `UmlExercise` as one user may see it; without task and points while it is locked. The solutions are fetched when a query asks for them. */
data class VisibleUmlExercise(
    val id: UUID,
    val assessmentId: UUID,
    val courseId: UUID,
    val description: String,
    val showSolution: Boolean,
    val tutorSolution: UmlDiagram?,
    val gradingRules: String?,
    val totalPoints: Int,
    val requiredPercentage: Double?,
)

@Service
@Transactional
class UmlExerciseService(
    private val exercises: UmlExerciseRepository,
    private val submissions: UmlSubmissionRepository,
    private val solutions: UmlSolutionRepository,
    private val queue: UmlEvaluationQueue,
    private val grading: UmlGradingService,
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val availability: UmlEvaluationAvailability,
    private val settings: SettingsService,
    private val events: DomainEvents,
) {
    // --- exercise ---

    /** Creates the assessment in the content module and the exercise, or neither. */
    fun createAssessment(assessmentInput: CreateAssessmentInput, input: CreateUmlExerciseInput, user: LoggedInUser): Assessment {
        val courseId = courses.courseIdOfChapter(assessmentInput.metadata.chapterId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        if (assessmentInput.metadata.type != ContentType.UML_EXERCISE) throw InvalidInputException("The content type must be UML_EXERCISE.")
        val assessment = contents.createAssessment(courseId, assessmentInput)
        val exercise = exercises.save(
            UmlExerciseEntity(
                assessmentId = assessment.id,
                courseId = courseId,
                description = formattedText(input.description, "description"),
                showSolution = input.showSolution,
                totalPoints = input.totalPoints,
                requiredPercentage = input.requiredPercentage,
                gradingRules = input.gradingRules,
                tutorSolution = input.tutorSolution?.toCode(),
            ),
        )
        publishContent(exercise)
        events.publish(
            NotificationEvent(
                courseId = courseId,
                userIds = emptyList(),
                serverSource = ServerSource.COURSE,
                title = "New UML exercise: ${assessmentInput.metadata.name}",
                link = "/courses/$courseId/uml/${assessment.id}",
                message = "",
            ),
        )
        return assessment
    }

    @Transactional(readOnly = true)
    fun exercise(assessmentId: UUID, user: LoggedInUser): VisibleUmlExercise {
        val exercise = accessible(assessmentId, user)
        val tutor = user.hasAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)
        val handedIn = !tutor && solutions.findAllByStudent(exercise.id!!, user.id).any { it.submittedAt != null }
        // who has handed in may still read what the result is about, even if the content was locked again
        val open = tutor || handedIn || contents.isAvailableToBeWorkedOn(exercise.assessmentId, user.id)
        return VisibleUmlExercise(
            id = exercise.id!!,
            assessmentId = exercise.assessmentId,
            courseId = exercise.courseId,
            description = if (open) exercise.description else "",
            showSolution = exercise.showSolution,
            tutorSolution = exercise.tutorSolution?.takeIf { tutor || exercise.showSolution && handedIn }?.toDto(),
            gradingRules = exercise.gradingRules?.takeIf { tutor },
            totalPoints = if (open) exercise.totalPoints else 0,
            requiredPercentage = exercise.requiredPercentage.takeIf { open },
        )
    }

    fun updateTutorSolution(assessmentId: UUID, tutorSolution: UmlDiagramInput, user: LoggedInUser) =
        update(assessmentId, UpdateUmlExerciseInput(tutorSolution = tutorSolution), user)

    fun update(assessmentId: UUID, input: UpdateUmlExerciseInput, user: LoggedInUser): VisibleUmlExercise {
        val exercise = exercises.lockByAssessmentId(assessmentId) ?: throw MeitrexNotFoundException("UmlExercise", assessmentId)
        user.requireAccessToCourse(exercise.courseId, UserRoleInCourse.ADMINISTRATOR)
        input.description?.let { exercise.description = formattedText(it, "description") }
        input.showSolution?.let { exercise.showSolution = it }
        input.tutorSolution?.let { exercise.tutorSolution = it.toCode() }
        input.gradingRules?.let { exercise.gradingRules = it }
        grading.reportingChanges(exercise) {
            input.totalPoints?.let { exercise.totalPoints = it }
            input.requiredPercentage?.let { exercise.requiredPercentage = it }
        }
        publishContent(exercise)
        return exercise(assessmentId, user)
    }

    @Transactional(readOnly = true)
    fun requireAccess(assessmentId: UUID, user: LoggedInUser) {
        accessible(assessmentId, user)
    }

    // --- solutions ---

    /** Everyone's for tutors, the own ones for students. */
    @Transactional(readOnly = true)
    fun submissions(exercise: VisibleUmlExercise, user: LoggedInUser): List<UmlStudentSubmission> {
        val found = if (user.hasAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)) solutions.findAllByExercise(exercise.id)
        else solutions.findAllByStudent(exercise.id, user.id)
        val dtos = found.toDtos(exercise.courseId, user)
        return found.zip(dtos).groupBy({ it.first.submission }, { it.second })
            .map { (submission, attempts) -> UmlStudentSubmission(submission.id, submission.studentId, attempts) }
    }

    /** Oldest first, a draft last. */
    @Transactional(readOnly = true)
    fun solutionsOf(exercise: VisibleUmlExercise, studentId: UUID, user: LoggedInUser): List<UmlStudentSolution> {
        if (studentId != user.id) user.requireAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)
        return solutions.findAllByStudent(exercise.id, studentId).toDtos(exercise.courseId, user)
    }

    fun createSolution(assessmentId: UUID, studentId: UUID, fromPrevious: Boolean, user: LoggedInUser): UmlStudentSolution {
        val exercise = accessible(assessmentId, user)
        requireMayWork(exercise, studentId, user)
        val submission = submission(exercise, studentId)
        val attempts = solutions.findAllByStudent(exercise.id!!, studentId)
        if (attempts.any { it.submittedAt == null }) throw InvalidInputException("An unsubmitted draft already exists.")
        requireAnotherAttempt(exercise, attempts, user)
        val diagram = if (!fromPrevious) UmlDiagramCode(START_DIAGRAM, "")
        else attempts.lastOrNull()?.diagram?.let { UmlDiagramCode(it.diagramCode, it.semanticModel) }
            ?: throw InvalidInputException("There is no previous solution.")
        return solutions.save(UmlSolutionEntity(submission, diagram)).toDto(exercise, user)
    }

    /** Saves the draft, creating it if there is none, and with [submit] hands it in. */
    fun saveSolution(
        assessmentId: UUID,
        studentId: UUID,
        diagram: UmlDiagramInput,
        solutionId: UUID?,
        submit: Boolean,
        user: LoggedInUser,
    ): UmlStudentSolution {
        val exercise = accessible(assessmentId, user)
        requireMayWork(exercise, studentId, user)
        val submission = submission(exercise, studentId)
        val attempts = solutions.findAllByStudent(exercise.id!!, studentId)
        val solution = if (solutionId != null) {
            attempts.find { it.id == solutionId }?.also { if (it.submittedAt != null) throw InvalidInputException("The solution is already submitted.") }
                ?: throw MeitrexNotFoundException("UmlSolution", solutionId)
        } else {
            attempts.find { it.submittedAt == null } ?: run {
                requireAnotherAttempt(exercise, attempts, user)
                UmlSolutionEntity(submission, diagram.toCode())
            }
        }
        solution.diagram = diagram.toCode()
        if (submit) solution.submittedAt = OffsetDateTime.now()
        val saved = solutions.saveAndFlush(solution)
        if (submit) {
            queue.supersede(submission.id, saved.id!!)
            if (availability.isOn(exercise.courseId) && settings.get(UML_AUTO_EVALUATION, exercise.courseId)) queue.enqueue(saved.id!!)
        }
        return saved.toDto(exercise, user)
    }

    /**
     * Tutors may ask for a new evaluation until one of them has graded. Students may only repeat one that led to nothing:
     * otherwise they could ask until they like the result.
     */
    fun evaluateLatest(assessmentId: UUID, studentId: UUID, user: LoggedInUser): UmlStudentSolution {
        val exercise = accessible(assessmentId, user)
        val tutor = user.hasAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)
        if (!tutor) requireOwn(exercise, studentId, user)
        if (!availability.isOn(exercise.courseId) || !tutor && !settings.get(UML_AUTO_EVALUATION, exercise.courseId)) throw FeatureDisabledException("The automatic evaluation")
        // from here on no tutor can grade in between
        submissions.findByExerciseIdAndStudentId(exercise.id!!, studentId)
        val latest = solutions.findAllByStudent(exercise.id!!, studentId).lastOrNull { it.submittedAt != null }
            ?: throw InvalidInputException("There is no submitted solution.")
        if (!tutor && latest.feedback != null) throw InvalidInputException("The solution is already graded.")
        if (latest.feedback?.tutorId != null) throw InvalidInputException("A tutor has already graded the solution.")
        queue.enqueue(latest.id!!)
        return latest.toDto(exercise, user)
    }

    fun gradeSolution(assessmentId: UUID, solutionId: UUID, points: Int, comment: String, user: LoggedInUser): UmlStudentSolution {
        val exercise = accessible(assessmentId, user, UserRoleInCourse.TUTOR)
        val solution = lockedSolution(exercise, solutionId)
        if (solution.submittedAt == null) throw InvalidInputException("The solution is not submitted yet.")
        if (points !in 0..exercise.totalPoints) throw InvalidInputException("The points must be between 0 and ${exercise.totalPoints}.")
        grading.applyTutorGrading(solution, points, formattedText(comment, "comment"), user.id)
        return solution.toDto(exercise, user)
    }

    /** Makes the result of the automatic evaluation the tutor's own. [feedbackId] names the one the tutor has looked at. */
    fun confirmEvaluation(assessmentId: UUID, solutionId: UUID, feedbackId: UUID, user: LoggedInUser): UmlStudentSolution {
        val exercise = accessible(assessmentId, user, UserRoleInCourse.TUTOR)
        val solution = lockedSolution(exercise, solutionId)
        val feedback = solution.feedback ?: throw InvalidInputException("The solution has no points to confirm yet.")
        if (feedback.tutorId != null) throw InvalidInputException("A tutor has already graded the solution.")
        if (feedback.feedbackId != feedbackId) throw InvalidInputException("There is a newer evaluation of this solution. Look at it before you confirm the points.")
        grading.applyTutorGrading(solution, feedback.points, feedback.comment, user.id)
        return solution.toDto(exercise, user)
    }

    // --- helpers ---

    /** For whoever changes feedback, see [UmlSubmissionRepository.lockBySolution]. */
    private fun lockedSolution(exercise: UmlExerciseEntity, solutionId: UUID): UmlSolutionEntity {
        if (submissions.lockBySolution(solutionId)?.exerciseId != exercise.id) throw MeitrexNotFoundException("UmlSolution", solutionId)
        return solutions.getOrThrow(solutionId)
    }

    private fun accessible(assessmentId: UUID, user: LoggedInUser, role: UserRoleInCourse = UserRoleInCourse.STUDENT): UmlExerciseEntity {
        val exercise = exercises.findByAssessmentId(assessmentId) ?: throw MeitrexNotFoundException("UmlExercise", assessmentId)
        user.requireAccessToCourse(exercise.courseId, role)
        return exercise
    }

    private fun requireOwn(exercise: UmlExerciseEntity, studentId: UUID, user: LoggedInUser) {
        if (studentId != user.id) throw NoAccessToCourseException(exercise.courseId, "Only students themselves may work on their solutions.")
    }

    /** Tutors may try an exercise out whenever they like. */
    private fun requireMayWork(exercise: UmlExerciseEntity, studentId: UUID, user: LoggedInUser) {
        requireOwn(exercise, studentId, user)
        if (!user.hasAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR) && !contents.isAvailableToBeWorkedOn(exercise.assessmentId, user.id)) {
            throw InvalidInputException("This content is not open yet.", "NOT_AVAILABLE")
        }
    }

    private fun submission(exercise: UmlExerciseEntity, studentId: UUID): UmlSubmissionEntity {
        submissions.createIfMissing(exercise.id!!, studentId)
        return submissions.findByExerciseIdAndStudentId(exercise.id!!, studentId)!!
    }

    /**
     * Assessments without a learning interval are not meant to be repeated; with one, students have to wait that many days
     * after each attempt.
     */
    private fun requireAnotherAttempt(exercise: UmlExerciseEntity, attempts: List<UmlSolutionEntity>, user: LoggedInUser) {
        val last = attempts.mapNotNull { it.submittedAt }.maxOrNull() ?: return
        val assessment = contents.contentsByIds(listOf(exercise.assessmentId)).firstOrNull() as? Assessment
        val days = assessment?.assessmentMetadata?.initialLearningInterval
            ?: throw InvalidInputException("This UML exercise is not repeatable. You cannot create another solution after submission.", "NOT_REPEATABLE")
        val tooEarly = last.plusDays(days.toLong()).isAfter(OffsetDateTime.now())
        if (tooEarly && !user.hasAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)) {
            throw InvalidInputException("You can start your next attempt $days day(s) after the last one.", "TOO_EARLY")
        }
    }

    private fun publishContent(exercise: UmlExerciseEntity) = events.publish(
        AssessmentContentMutatedEvent(
            exercise.courseId, exercise.assessmentId, AssessmentType.UML_EXERCISE,
            listOf(AssessmentContentMutatedEvent.TaskInformation(exercise.assessmentId, plainText(exercise.description))),
        ),
    )

    private fun UmlDiagramInput.toCode(): UmlDiagramCode {
        if (diagramCode.length > MAX_DIAGRAM_LENGTH || semanticModel.orEmpty().length > MAX_DIAGRAM_LENGTH) {
            throw InvalidInputException("The diagram is too large.")
        }
        return UmlDiagramCode(diagramCode, semanticModel)
    }

    private fun UmlDiagramCode.toDto() = UmlDiagram(diagramCode, semanticModel)

    private fun UmlSolutionEntity.toDto(exercise: UmlExerciseEntity, user: LoggedInUser) = listOf(this).toDtos(exercise.courseId, user).single()

    private fun List<UmlSolutionEntity>.toDtos(courseId: UUID, user: LoggedInUser): List<UmlStudentSolution> {
        val statuses = queue.statuses(mapNotNull { it.id })
        val evaluates = availability.isOn(courseId)
        val tutor = user.hasAccessToCourse(courseId, UserRoleInCourse.TUTOR)
        return map { solution ->
            UmlStudentSolution(
                id = solution.id!!,
                submittedAt = solution.submittedAt,
                diagram = solution.diagram.toDto(),
                // while AI is off nothing is evaluated: the solution waits for a tutor
                evaluationStatus = statuses[solution.id]?.takeIf { evaluates || it !in WAITING },
                feedback = solution.feedback?.let {
                    UmlFeedback(
                        it.feedbackId, it.comment, it.points,
                        gradedByTutor = it.tutorId != null,
                        provisional = it.provisional,
                        modelDifferences = it.modelDifferences?.takeIf { tutor },
                        withheldComment = it.withheldComment?.takeIf { tutor },
                        withheldReason = it.withheldReason?.takeIf { tutor },
                    )
                },
            )
        }
    }

    private companion object {
        const val MAX_DIAGRAM_LENGTH = 100_000
        val WAITING = setOf(UmlEvaluationStatus.ENQUEUED, UmlEvaluationStatus.PROCESSING)
        val START_DIAGRAM = """
            classDiagram {
                class("Person") {
                    public {
                        name : string
                    }
                } layout {
                    pos = apos(0, 0)
                }

                class("Book") {
                    public {
                        title : string
                    }
                } layout {
                    pos = apos(400, 0)
                }

                Person -- Book
            }
        """.trimIndent()
    }
}
