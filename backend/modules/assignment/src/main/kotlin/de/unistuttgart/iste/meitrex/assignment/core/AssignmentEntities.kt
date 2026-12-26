package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.generated.dto.AssignmentType
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.CascadeType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.LockModeType
import jakarta.persistence.MapKeyColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderColumn
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.io.Serializable
import java.time.OffsetDateTime
import java.util.UUID

@Entity
@Table(schema = "assignment", name = "assignment")
class AssignmentEntity(
    @Id
    val assessmentId: UUID,
    val courseId: UUID,
    @Enumerated(EnumType.STRING)
    val assignmentType: AssignmentType,
    var totalCredits: Double,
    var requiredPercentage: Double? = null,
    var date: OffsetDateTime? = null,
    var description: String? = null,
) : WithId<UUID> {
    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "assessment_id", nullable = false)
    @OrderColumn(name = "position")
    val exercises: MutableList<AssignmentExerciseEntity> = mutableListOf()

    override val id: UUID get() = assessmentId

    /** The programming module owns the exercise and its results, and reports the progress. */
    val isCode: Boolean get() = assignmentType == AssignmentType.CODE_ASSIGNMENT

    /** Maximum credits by item, for everything a tutor grades: subexercises, and exercises without any. */
    val gradedItems: Map<UUID, Double>
        get() = exercises.flatMap { exercise ->
            if (exercise.subexercises.isEmpty()) listOf(exercise.itemId to exercise.totalCredits)
            else exercise.subexercises.map { it.itemId to it.totalCredits }
        }.toMap()

    val passingShare: Double get() = requiredPercentage ?: DEFAULT_REQUIRED_PERCENTAGE
}

const val DEFAULT_REQUIRED_PERCENTAGE = 0.5

@Entity
@Table(schema = "assignment", name = "exercise")
class AssignmentExerciseEntity(
    @Id
    val itemId: UUID,
    var totalCredits: Double,
    var number: String? = null,
    var tutorFeedback: String? = null,
) : WithId<UUID> {
    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "exercise_id", nullable = false)
    @OrderColumn(name = "position")
    val subexercises: MutableList<AssignmentSubexerciseEntity> = mutableListOf()

    override val id: UUID get() = itemId
}

@Entity
@Table(schema = "assignment", name = "subexercise")
class AssignmentSubexerciseEntity(
    @Id
    val itemId: UUID,
    var totalCredits: Double,
    var number: String? = null,
    var tutorFeedback: String? = null,
) : WithId<UUID> {
    override val id: UUID get() = itemId
}

@Embeddable
data class GradingId(val assessmentId: UUID, val studentId: UUID) : Serializable

@Entity
@Table(schema = "assignment", name = "grading")
class AssignmentGradingEntity(
    @EmbeddedId
    override val id: GradingId,
    var date: OffsetDateTime? = null,
    /** Null if the assignment has exercises: then [itemCredits] count. Also null while there is no result. */
    var achievedCredits: Double? = null,
    /** Fingerprint of the result last reported as progress. */
    var reported: UUID? = null,
    /** Fingerprint of the points the student was last told about. Null while there are none to see. */
    var announced: UUID? = null,
) : WithId<GradingId> {
    /** By id of the subexercise, or of the exercise if it has none. */
    @ElementCollection
    @CollectionTable(
        schema = "assignment", name = "item_grading",
        joinColumns = [JoinColumn(name = "assessment_id"), JoinColumn(name = "student_id")],
    )
    @MapKeyColumn(name = "item_id")
    @Column(name = "achieved_credits")
    val itemCredits: MutableMap<UUID, Double> = mutableMapOf()
}

interface AssignmentRepository : MeitrexRepository<AssignmentEntity, UUID> {
    /** Keeps the exercises as they are, but lets others grade at the same time. */
    @Query("select a from AssignmentEntity a where a.assessmentId = :id")
    @Lock(LockModeType.PESSIMISTIC_READ)
    fun lockForGrading(id: UUID): AssignmentEntity?

    @Query("select a from AssignmentEntity a where a.assessmentId = :id")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun lock(id: UUID): AssignmentEntity?

    /** Exercises and gradings go with it. */
    @Modifying
    @Query("delete from AssignmentEntity a where a.assessmentId in :ids")
    fun deleteByIds(ids: Collection<UUID>)
}

interface AssignmentGradingRepository : MeitrexRepository<AssignmentGradingEntity, GradingId> {
    /** Of an assignment without exercises; null while nobody has credits. */
    @Query("select max(g.achievedCredits) from AssignmentGradingEntity g where g.id.assessmentId = :assessmentId")
    fun highestCredits(assessmentId: UUID): Double?

    @Query("select g from AssignmentGradingEntity g left join fetch g.itemCredits where g.id.assessmentId = :assessmentId")
    fun findAllByAssessment(assessmentId: UUID): List<AssignmentGradingEntity>

    @Query("select g from AssignmentGradingEntity g left join fetch g.itemCredits where g.id.assessmentId = :assessmentId and g.id.studentId in :studentIds")
    fun findAllOfStudents(assessmentId: UUID, studentIds: Collection<UUID>): List<AssignmentGradingEntity>

    @Query("select g from AssignmentGradingEntity g left join fetch g.itemCredits where g.id.studentId = :studentId and g.id.assessmentId in :assessmentIds")
    fun findAllOfStudent(studentId: UUID, assessmentIds: Collection<UUID>): List<AssignmentGradingEntity>

    @Modifying(flushAutomatically = true)
    @Query(
        "insert into assignment.grading (assessment_id, student_id) values (:assessmentId, :studentId) on conflict do nothing",
        nativeQuery = true,
    )
    fun createIfMissing(assessmentId: UUID, studentId: UUID)

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from AssignmentGradingEntity g where g.id.assessmentId = :assessmentId and g.id.studentId in :studentIds order by g.id.studentId")
    fun lock(assessmentId: UUID, studentIds: Collection<UUID>): List<AssignmentGradingEntity>
}
