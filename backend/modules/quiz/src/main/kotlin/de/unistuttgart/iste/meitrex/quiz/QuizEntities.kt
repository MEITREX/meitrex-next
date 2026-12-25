package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.generated.dto.QuestionPoolingMode
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.LockModeType
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnTransformer
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.io.Serializable
import java.time.OffsetDateTime
import java.util.UUID

@Entity
@Table(schema = "quiz", name = "quiz")
class QuizEntity(
    @Id
    @Column(name = "assessment_id")
    override val id: UUID,
    val courseId: UUID,
    var requiredCorrectAnswers: Int,
    @Enumerated(EnumType.STRING)
    var questionPoolingMode: QuestionPoolingMode,
    var numberOfRandomlySelectedQuestions: Int?,
) : WithId<UUID> {
    @OneToMany(mappedBy = "quiz", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("number")
    val questions: MutableList<QuestionEntity> = mutableListOf()

    /** Hibernate sorts on loading only. */
    val questionsInOrder: List<QuestionEntity> get() = questions.sortedBy { it.number }

    /** How many questions one round of the quiz has. */
    val questionsPerRound: Int
        get() = if (questionPoolingMode == QuestionPoolingMode.RANDOM) {
            minOf(numberOfRandomlySelectedQuestions ?: questions.size, questions.size)
        } else {
            questions.size
        }
}

@Entity
@Table(schema = "quiz", name = "question")
class QuestionEntity(
    @Id
    @Column(name = "item_id")
    override val id: UUID,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "quiz_id")
    val quiz: QuizEntity,
    var number: Int,
    @Convert(converter = QuestionBodyConverter::class)
    @Column(columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    var body: QuestionBody,
) : WithId<UUID>

/** One answer of one user, kept as the basis of statistics about questions. Only the newest ones, see [QuestionResultRepository.deleteOld]. */
@Entity
@Table(schema = "quiz", name = "question_result")
class QuestionResultEntity(
    val questionId: UUID,
    val userId: UUID,
    val correct: Boolean,
    val usedHint: Boolean,
    val answeredAt: OffsetDateTime,
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override val id: UUID? = null
}

@Embeddable
data class QuizAndUser(val quizId: UUID, val userId: UUID) : Serializable

/** The questions drawn from a RANDOM quiz for one student. It exists until the student submits the answers. */
@Entity
@Table(schema = "quiz", name = "question_selection")
class QuestionSelectionEntity(
    @EmbeddedId
    override val id: QuizAndUser,
    @JdbcTypeCode(SqlTypes.ARRAY)
    var questionIds: List<UUID>,
) : WithId<QuizAndUser>

interface QuizRepository : MeitrexRepository<QuizEntity, UUID> {
    /** Serialises changes to one quiz, because several fields of one `mutateQuiz` may run at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from QuizEntity q where q.id = :id")
    fun findLocked(id: UUID): QuizEntity?

    @Query("select q.quiz from QuestionEntity q where q.id = :questionId")
    fun findByQuestion(questionId: UUID): QuizEntity?

    /** One statement, so that it may run twice at the same time; the database deletes what belongs to the quizzes. */
    @Modifying
    @Query("delete from QuizEntity q where q.id in :ids")
    fun deleteByIds(ids: Collection<UUID>)
}

interface QuestionResultRepository : MeitrexRepository<QuestionResultEntity, UUID> {
    /** Keeps the newest [keep] answers of the user to each of the questions. */
    @Modifying(flushAutomatically = true)
    @Query(
        """delete from quiz.question_result where id in (
               select id from (
                   select id, row_number() over (partition by question_id order by answered_at desc) as age
                   from quiz.question_result where user_id = :userId and question_id in (:questionIds)
               ) results where age > :keep)""",
        nativeQuery = true,
    )
    fun deleteOld(userId: UUID, questionIds: Collection<UUID>, keep: Int)
}

interface QuestionSelectionRepository : MeitrexRepository<QuestionSelectionEntity, QuizAndUser> {
    @Modifying
    @Query(
        """insert into quiz.question_selection (quiz_id, user_id)
           select assessment_id, :userId from quiz.quiz where assessment_id in (:quizIds) order by assessment_id
           on conflict do nothing""",
        nativeQuery = true,
    )
    fun createMissing(quizIds: Collection<UUID>, userId: UUID)

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from QuestionSelectionEntity s where s.id.userId = :userId and s.id.quizId in :quizIds order by s.id.quizId")
    fun findLocked(quizIds: Collection<UUID>, userId: UUID): List<QuestionSelectionEntity>
}
