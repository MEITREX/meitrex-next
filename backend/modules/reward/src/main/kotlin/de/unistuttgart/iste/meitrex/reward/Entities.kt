package de.unistuttgart.iste.meitrex.reward

import de.unistuttgart.iste.meitrex.generated.dto.RewardChangeReason
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.LockModeType
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import java.io.Serializable
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

@Embeddable
data class RewardScoresId(val courseId: UUID, val userId: UUID) : Serializable

/** All scores of a user in a course. */
@Entity
@Table(name = "reward_scores", schema = "reward")
class RewardScoresEntity(
    @EmbeddedId override val id: RewardScoresId,
    var health: Int,
    var fitness: Int,
    var growth: Int,
    var growthPercentage: Double,
    /** Planned for competitions between students; nothing changes it so far. */
    var strength: Int,
    var power: Int,
    /** Contents that were due for repetition at the last daily calculation and have not been repeated since. */
    @JdbcTypeCode(SqlTypes.ARRAY) var dueForRepetition: List<UUID>,
    /** Day of the last daily calculation. */
    var calculatedOn: LocalDate?,
) : WithId<RewardScoresId>

enum class ScoreType { HEALTH, FITNESS, GROWTH, STRENGTH, POWER }

@Entity
@Table(name = "reward_log", schema = "reward")
class RewardLogEntity(
    val courseId: UUID,
    val userId: UUID,
    @Enumerated(EnumType.STRING) val score: ScoreType,
    val date: OffsetDateTime,
    val oldValue: Int,
    val newValue: Int,
    @Enumerated(EnumType.STRING) val reason: RewardChangeReason,
    @JdbcTypeCode(SqlTypes.ARRAY) val contentIds: List<UUID>,
) : WithId<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override var id: Long? = null
}

interface PowerOfUser {
    val userId: UUID
    val power: Int
}

interface RewardScoresRepository : MeitrexRepository<RewardScoresEntity, RewardScoresId> {
    @Query("select s from RewardScoresEntity s where s.id.userId = :userId and s.id.courseId in :courseIds")
    fun findByUser(userId: UUID, courseIds: Collection<UUID>): List<RewardScoresEntity>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RewardScoresEntity s where s.id = :id")
    fun findLocked(id: RewardScoresId): RewardScoresEntity?

    @Query("select s.id.userId as userId, s.power as power from RewardScoresEntity s where s.id.courseId = :courseId order by s.power desc, s.id.userId")
    fun powerInCourse(courseId: UUID): List<PowerOfUser>

    @Query("select distinct s.id.courseId from RewardScoresEntity s where s.calculatedOn is null or s.calculatedOn < :today")
    fun coursesToCalculate(today: LocalDate): List<UUID>

    /** Another replica doing the same waits here and then finds nothing left to do. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """select s from RewardScoresEntity s
           where s.id.courseId = :courseId and (s.calculatedOn is null or s.calculatedOn < :today) order by s.id.userId limit 100""",
    )
    fun nextToCalculate(courseId: UUID, today: LocalDate): List<RewardScoresEntity>
}

interface RewardLogRepository : MeitrexRepository<RewardLogEntity, Long> {
    /** Newest first. */
    fun findByUserIdAndCourseIdInOrderByIdDesc(userId: UUID, courseIds: Collection<UUID>): List<RewardLogEntity>
}
