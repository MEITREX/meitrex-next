package de.unistuttgart.iste.meitrex.media.submission

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Status
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.CascadeType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.LockModeType
import jakarta.persistence.ManyToOne
import jakarta.persistence.MapKeyColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import org.hibernate.annotations.DynamicUpdate
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.OffsetDateTime
import java.util.UUID

/** The hand-in half of a submission assessment; the content module holds the other half under the same id. */
@Entity
@Table(schema = "media", name = "submission_exercise")
class SubmissionExerciseEntity(
    @Id
    @Column(name = "assessment_id")
    override val id: UUID,
    val courseId: UUID,
    var endDate: OffsetDateTime,
) : WithId<UUID> {
    @OneToMany(mappedBy = "exercise", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("number")
    var tasks: MutableList<TaskEntity> = mutableListOf()

    /** What lecturers provide, such as the exercise sheet. */
    @OneToMany(mappedBy = "exercise", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("createdAt")
    var files: MutableList<SubmissionFileEntity> = mutableListOf()

    @OneToMany(mappedBy = "exercise", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("createdAt")
    var solutions: MutableList<SolutionEntity> = mutableListOf()

    val isOver: Boolean get() = endDate.isBefore(OffsetDateTime.now())
}

@Entity
@Table(schema = "media", name = "submission_task")
class TaskEntity(
    @Id
    @Column(name = "item_id")
    override val id: UUID,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "exercise_id")
    val exercise: SubmissionExerciseEntity,
    var name: String,
    var number: Int,
    var maxScore: Int,
) : WithId<UUID>

/** What one student hands in at one time, and its result. */
@Entity
@DynamicUpdate // the student may hand in another file while a lecturer grades
@Table(schema = "media", name = "submission_solution")
class SolutionEntity(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "exercise_id")
    val exercise: SubmissionExerciseEntity,
    val userId: UUID,
    val userName: String,
    val firstName: String,
    val lastName: String,
) : WithId<UUID> {
    constructor(exercise: SubmissionExerciseEntity, user: LoggedInUser) : this(exercise, user.id, user.userName, user.firstName, user.lastName)

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override var id: UUID? = null

    val createdAt: OffsetDateTime = OffsetDateTime.now()

    /** When the last file was handed in. */
    var submissionDate: OffsetDateTime? = null

    @Enumerated(EnumType.STRING)
    var status: Status = Status.pending

    /** Points by task. Those of a task without an entry have not been entered yet, which is not the same as 0. */
    @ElementCollection
    @CollectionTable(schema = "media", name = "submission_score", joinColumns = [JoinColumn(name = "solution_id")])
    @MapKeyColumn(name = "item_id")
    @Column(name = "score")
    var scores: MutableMap<UUID, Int> = mutableMapOf()

    @OneToMany(mappedBy = "solution", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("createdAt")
    var files: MutableList<SubmissionFileEntity> = mutableListOf()
}

/** Belongs either to an exercise or to a solution. */
@Entity
@Table(schema = "media", name = "submission_file")
class SubmissionFileEntity(
    val name: String,
    @Column(updatable = false)
    val uploaderId: UUID,
    /** In bytes; until the file has arrived, what the browser announced. */
    var size: Long,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "exercise_id")
    val exercise: SubmissionExerciseEntity? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    val solution: SolutionEntity? = null,
) : WithId<UUID> {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override var id: UUID? = null

    val createdAt: OffsetDateTime = OffsetDateTime.now()

    /** Null until the file has been uploaded and accepted. */
    var objectKey: String? = null
}

interface SubmissionExerciseRepository : MeitrexRepository<SubmissionExerciseEntity, UUID> {
    /** Those that still exist, in the order of their ids: the events of a deleted course arrive at the same time. */
    @Query("select assessment_id from media.submission_exercise where assessment_id in (:ids) or course_id = :courseId order by assessment_id for update", nativeQuery = true)
    fun lockIds(ids: Collection<UUID>, courseId: UUID?): List<UUID>

    /** Keeps those the user has solutions for from being deleted meanwhile, which would lock the same rows in another order. */
    @Query(
        """select assessment_id from media.submission_exercise e
           where exists (select 1 from media.submission_solution s where s.exercise_id = e.assessment_id and s.user_id = :userId)
             and (cast(:courseId as uuid) is null or course_id = cast(:courseId as uuid))
           order by assessment_id for key share""",
        nativeQuery = true,
    )
    fun keepIdsSolvedBy(userId: UUID, courseId: UUID?): List<UUID>

    /** With tasks, solutions and files. */
    @Modifying
    @Query("delete from media.submission_exercise where assessment_id in (:ids)", nativeQuery = true)
    fun deleteAllCascading(ids: Collection<UUID>): Int
}

interface SolutionRepository : MeitrexRepository<SolutionEntity, UUID> {
    /** Several tutors may grade at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SolutionEntity s where s.id = :id")
    fun lockById(id: UUID): SolutionEntity?

    fun countByExerciseIdAndUserId(exerciseId: UUID, userId: UUID): Int

    /** Until commit nobody else counts what this student has handed in for this exercise. */
    @Query("select 1 from pg_advisory_xact_lock(hashtextextended(:handIn, 0))", nativeQuery = true)
    fun lockHandIn(handIn: String): Int

    @Query("select id from media.submission_solution where user_id = :userId and exercise_id in (:exerciseIds) order by id for update", nativeQuery = true)
    fun lockIds(userId: UUID, exerciseIds: Collection<UUID>): List<UUID>

    @Query("select id from media.submission_solution where exercise_id in (:exerciseIds) order by id for update", nativeQuery = true)
    fun lockIdsOfExercises(exerciseIds: Collection<UUID>): List<UUID>

    /** With results and files. */
    @Modifying
    @Query("delete from media.submission_solution where id in (:ids)", nativeQuery = true)
    fun deleteAllCascading(ids: Collection<UUID>): Int
}

interface SubmissionFileRepository : MeitrexRepository<SubmissionFileEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from SubmissionFileEntity f where f.id = :id")
    fun lockById(id: UUID): SubmissionFileEntity?

    /** Null for files of an exercise. Loads no entity, which would be outdated once the lock is there. */
    @Query("select solution_id from media.submission_file where id = :id", nativeQuery = true)
    fun findSolutionId(id: UUID): UUID?

    @Query(
        """select f.id from media.submission_file f left join media.submission_solution s on s.id = f.solution_id
           where coalesce(f.exercise_id, s.exercise_id) in (:exerciseIds)""",
        nativeQuery = true,
    )
    fun findIdsByExercises(exerciseIds: Collection<UUID>): List<UUID>

    @Query("select coalesce(sum(f.size), 0) from SubmissionFileEntity f where f.solution.exercise.id = :exerciseId and f.solution.userId = :userId")
    fun sizeOfHandIns(exerciseId: UUID, userId: UUID): Long

    @Query("select id from media.submission_file where solution_id in (:solutionIds)", nativeQuery = true)
    fun findIdsBySolutions(solutionIds: Collection<UUID>): List<UUID>

    @Modifying
    @Query(
        """update media.submission_file set uploader_id = :newUploaderId where uploader_id = :uploaderId and exercise_id in
           (select assessment_id from media.submission_exercise where cast(:courseId as uuid) is null or course_id = cast(:courseId as uuid))""",
        nativeQuery = true,
    )
    fun handOverExerciseFiles(uploaderId: UUID, newUploaderId: UUID, courseId: UUID?)

    /** Empty if the files are gone. The keys in the database, which may be newer than those in entities loaded before. */
    @Query("select object_key from media.submission_file where id in (:ids) order by id for update", nativeQuery = true)
    fun lockObjectKeys(ids: Collection<UUID>): List<String?>
}
