package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.LockModeType
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.OffsetDateTime
import java.util.UUID

/**
 * HyLiMo code and the model the editor derives from it. For students the code counts: only their browser can derive the
 * model, so nothing guarantees that it belongs to the code.
 */
@Embeddable
class UmlDiagramCode(
    @Column(name = "diagram_code")
    val diagramCode: String = "",
    val semanticModel: String? = null,
)

@Entity
@Table(schema = "assignment", name = "uml_exercise")
class UmlExerciseEntity(
    val assessmentId: UUID,
    val courseId: UUID,
    var description: String,
    var showSolution: Boolean,
    var totalPoints: Int,
    var requiredPercentage: Double,
    var gradingRules: String?,
    @Embedded
    var tutorSolution: UmlDiagramCode?,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID>

/** All attempts of one student. */
@Entity
@Table(schema = "assignment", name = "uml_submission")
class UmlSubmissionEntity(
    @Id
    override val id: UUID,
    val exerciseId: UUID,
    val studentId: UUID,
) : WithId<UUID>

@Entity
@Table(schema = "assignment", name = "uml_solution")
class UmlSolutionEntity(
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "submission_id")
    val submission: UmlSubmissionEntity,
    @Embedded
    var diagram: UmlDiagramCode,
    /** Null while the solution is a draft. */
    var submittedAt: OffsetDateTime? = null,
    @Embedded
    var feedback: UmlFeedbackData? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID>

@Embeddable
class UmlFeedbackData(
    @Column(name = "feedback_id")
    val feedbackId: UUID,
    @Column(name = "feedback_comment")
    val comment: String,
    @Column(name = "feedback_points")
    val points: Int,
    /** Null if a language model graded. */
    @Column(name = "feedback_tutor_id")
    val tutorId: UUID?,
    /** How the student's model differs from the code. Only for tutors. */
    @Column(name = "feedback_differences")
    val modelDifferences: String? = null,
    /** The points do not count as progress until a tutor confirms them. */
    @Column(name = "feedback_provisional")
    val provisional: Boolean = false,
    /** What the language model wrote, as HTML, if [comment] replaces it because of [withheldReason]. Only for tutors. */
    @Column(name = "feedback_withheld_comment")
    val withheldComment: String? = null,
    @Column(name = "feedback_withheld_reason")
    val withheldReason: String? = null,
)

interface UmlExerciseRepository : MeitrexRepository<UmlExerciseEntity, UUID> {
    fun findByAssessmentId(assessmentId: UUID): UmlExerciseEntity?

    /** Nested mutations of one request run side by side, so changes have to queue up. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from UmlExerciseEntity e where e.assessmentId = :assessmentId")
    fun lockByAssessmentId(assessmentId: UUID): UmlExerciseEntity?

    /** Everything students did goes with it. */
    @Modifying
    @Query("delete from UmlExerciseEntity e where e.assessmentId in :assessmentIds")
    fun deleteByAssessmentIds(assessmentIds: Collection<UUID>)
}

interface UmlSubmissionRepository : MeitrexRepository<UmlSubmissionEntity, UUID> {
    @Modifying(flushAutomatically = true)
    @Query(
        "insert into assignment.uml_submission (id, exercise_id, student_id) values (gen_random_uuid(), :exerciseId, :studentId) on conflict do nothing",
        nativeQuery = true,
    )
    fun createIfMissing(exerciseId: UUID, studentId: UUID)

    /** Lets a student do one thing at a time, so that there is never a second draft. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findByExerciseIdAndStudentId(exerciseId: UUID, studentId: UUID): UmlSubmissionEntity?

    /**
     * The same lock for whoever changes feedback. Take it before reading the solution and before touching its job in the
     * [UmlEvaluationQueue].
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UmlSubmissionEntity u where u.id = (select s.submission.id from UmlSolutionEntity s where s.id = :solutionId)")
    fun lockBySolution(solutionId: UUID): UmlSubmissionEntity?
}

interface UmlSolutionRepository : MeitrexRepository<UmlSolutionEntity, UUID> {
    fun existsBySubmissionAndSubmittedAtAfter(submission: UmlSubmissionEntity, time: OffsetDateTime): Boolean

    @Query("select s from UmlSolutionEntity s join fetch s.submission u where u.exerciseId = :exerciseId order by s.submittedAt asc nulls last")
    fun findAllByExercise(exerciseId: UUID): List<UmlSolutionEntity>

    @Query(
        """select s from UmlSolutionEntity s join fetch s.submission u
           where u.exerciseId = :exerciseId and u.studentId = :studentId order by s.submittedAt asc nulls last""",
    )
    fun findAllByStudent(exerciseId: UUID, studentId: UUID): List<UmlSolutionEntity>
}
