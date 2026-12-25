package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent.TaskInformation
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateQuizInput
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.QuestionPoolingMode
import de.unistuttgart.iste.meitrex.generated.dto.Quiz
import de.unistuttgart.iste.meitrex.generated.dto.QuizAssessment
import de.unistuttgart.iste.meitrex.generated.dto.QuizOutput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.util.embeddedMediaRecords
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
@Transactional
class QuizService(
    private val quizzes: QuizRepository,
    private val content: ContentApi,
    private val selections: QuestionSelections,
    private val courses: CourseApi,
    private val settings: SettingsService,
    private val events: DomainEvents,
) {
    /**
     * Quizzes by id, without those that do not exist or that [user] may not see. Quizzes a student may not work on yet
     * come without questions. Stores which questions of RANDOM quizzes a student got.
     */
    fun visibleTo(user: LoggedInUser, ids: Collection<UUID>): Map<UUID, Quiz> {
        val (ofStaff, ofStudent) = quizzes.findAllById(ids)
            .filter { user.hasAccessToCourse(it.courseId) }
            .partition { user.isStaffOf(it.courseId) }
        return ofStaff.associate { it.id to it.toDto() } + forStudent(user, ofStudent)
    }

    private fun forStudent(user: LoggedInUser, quizzes: List<QuizEntity>): Map<UUID, Quiz> {
        if (quizzes.isEmpty()) return emptyMap()
        val available = content.contentIdsAvailableTo(user.id, quizzes.map { it.courseId }.distinct()).toSet()
        val (random, ordered) = quizzes.filter { it.id in available }.partition { it.questionPoolingMode == QuestionPoolingMode.RANDOM }
        val questions = ordered.associate { it.id to it.questionsInOrder } + selections.draw(random, user.id)
        return quizzes.associate {
            it.id to it.toStudentDto(questions[it.id].orEmpty(), withSolutions = !hidesSolutions(it.courseId, user))
        }
    }

    fun hidesSolutions(courseId: UUID, user: LoggedInUser): Boolean =
        !user.isStaffOf(courseId) && settings.get(SERVER_SIDE_CORRECTION, courseId)

    fun create(assessmentInput: CreateAssessmentInput, quizInput: CreateQuizInput, user: LoggedInUser): QuizAssessment {
        requireValid(assessmentInput.metadata.type == ContentType.QUIZ) { "The content type of a quiz must be QUIZ" }
        val courseId = courses.courseIdOfChapter(assessmentInput.metadata.chapterId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        val assessment = content.createAssessment(courseId, assessmentInput) as QuizAssessment
        quizzes.save(
            QuizEntity(
                assessment.id,
                courseId,
                quizInput.requiredCorrectAnswers,
                quizInput.questionPoolingMode,
                quizInput.numberOfRandomlySelectedQuestions,
            ),
        )
        events.publish(
            NotificationEvent(
                courseId = courseId,
                userIds = emptyList(),
                serverSource = ServerSource.QUIZ,
                title = "New quiz: ${assessmentInput.metadata.name}",
                link = "/courses/$courseId/quiz/${assessment.id}",
                message = "",
            ),
        )
        return assessment
    }

    @Transactional(readOnly = true)
    fun requireAdministration(quizId: UUID, user: LoggedInUser) =
        user.requireAccessToCourse(quizzes.getOrThrow(quizId).courseId, UserRoleInCourse.ADMINISTRATOR)

    fun delete(quizId: UUID, user: LoggedInUser): UUID {
        requireAdministration(quizId, user)
        quizzes.getOrThrow(quizId).questions.forEach { events.publish(ItemChangeEvent(it.id, CrudOperation.DELETE)) }
        quizzes.deleteByIds(listOf(quizId))
        content.deleteContent(quizId)
        return quizId
    }

    @ApplicationModuleListener
    fun onContentDeleted(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) quizzes.deleteByIds(event.contentIds)
    }

    fun addQuestion(quizId: UUID, item: CreateItemInput, number: Int?, body: QuestionBody): QuizOutput {
        body.validate()
        val quiz = locked(quizId)
        val position = number ?: ((quiz.questions.maxOfOrNull { it.number } ?: 0) + 1)
        requireValid(position > 0) { "Question number must be positive" }
        requireValid(quiz.questions.none { it.number == position }) {
            "Question number must be unique, but the number $position is already used."
        }
        val question = QuestionEntity(content.addItem(quizId, item).id, quiz, position, body)
        quiz.questions += question
        publishText(quiz)
        return quiz.toOutput(question)
    }

    fun updateQuestion(quizId: UUID, item: ItemInput, questionId: UUID, body: QuestionBody): QuizOutput {
        body.validate()
        requireValid(item.id == null || item.id == questionId) { "The item does not belong to the question" }
        val quiz = locked(quizId)
        val question = quiz.questions.find { it.id == questionId } ?: throw questionNotFound("id $questionId", quizId)
        val previous = question.body
        requireValid(previous::class == body::class) { "The type of a question cannot be changed" }
        content.updateItem(quizId, item.copy(id = questionId))
        question.body = if (body is MultipleChoice && previous is MultipleChoice) body.withIdsOf(previous) else body
        publishText(quiz)
        return quiz.toOutput(question)
    }

    fun removeQuestion(quizId: UUID, number: Int): Quiz {
        val quiz = locked(quizId)
        val question = quiz.question(number)
        quiz.questions -= question
        quiz.questions.filter { it.number > number }.forEach { it.number-- }
        events.publish(ItemChangeEvent(question.id, CrudOperation.DELETE))
        publishText(quiz)
        return quiz.toDto()
    }

    fun switchQuestions(quizId: UUID, firstNumber: Int, secondNumber: Int): Quiz = change(quizId) {
        val first = question(firstNumber)
        val second = question(secondNumber)
        first.number = secondNumber
        second.number = firstNumber
    }

    /** Changes the quiz itself, not the text of its questions. */
    fun change(quizId: UUID, change: QuizEntity.() -> Unit): Quiz = locked(quizId).apply(change).toDto()

    private fun locked(quizId: UUID): QuizEntity = quizzes.findLocked(quizId) ?: throw MeitrexNotFoundException("Quiz", quizId)

    private fun QuizEntity.question(number: Int) =
        questions.find { it.number == number } ?: throw questionNotFound("number $number", id)

    private fun QuizEntity.toOutput(modified: QuestionEntity): QuizOutput {
        val pool = questionsInOrder.map { it.toDto(withSolution = true) }
        return QuizOutput(id, pool, pool.first { it.itemId == modified.id })
    }

    private fun publishText(quiz: QuizEntity) = events.publish(
        AssessmentContentMutatedEvent(
            quiz.courseId,
            quiz.id,
            AssessmentType.QUIZ,
            quiz.questionsInOrder.map { TaskInformation(it.id, it.body.publicText()) },
            embeddedMediaRecords(quiz.questions.map { QuestionBodyConverter().convertToDatabaseColumn(it.body) }),
        ),
    )
}

/** Tutors and above, who may try everything out whenever they like. */
internal fun LoggedInUser.isStaffOf(courseId: UUID) = hasAccessToCourse(courseId, UserRoleInCourse.TUTOR)

internal fun questionNotFound(what: String, quizId: UUID) = MeitrexNotFoundException("Question with $what not found in quiz with id $quizId.")
