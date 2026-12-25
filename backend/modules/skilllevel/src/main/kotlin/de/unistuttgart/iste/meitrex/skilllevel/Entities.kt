package de.unistuttgart.iste.meitrex.skilllevel

import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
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
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import java.io.Serializable
import java.time.OffsetDateTime
import java.util.UUID

/** How hard an item is, learned from the answers of all users. */
@Entity
@Table(name = "item_difficulty", schema = "skilllevel")
class ItemDifficultyEntity(
    @Id override val id: UUID,
    override var rating: Float = 0f,
    override var attempts: Int = 0,
) : WithId<UUID>, Rating

@Embeddable
data class SkillAbilityId(val userId: UUID, val skillId: UUID) : Serializable

@Entity
@Table(name = "skill_ability", schema = "skilllevel")
class SkillAbilityEntity(
    @EmbeddedId override val id: SkillAbilityId,
    override var rating: Float = 0f,
    override var attempts: Int = 0,
) : WithId<SkillAbilityId>, Rating

@Embeddable
data class BloomAbilityId(val userId: UUID, @Enumerated(EnumType.STRING) val bloomLevel: BloomLevel) : Serializable

/** The ability of a user on one of Bloom's levels, over all skills and courses. */
@Entity
@Table(name = "bloom_ability", schema = "skilllevel")
class BloomAbilityEntity(
    @EmbeddedId override val id: BloomAbilityId,
    override var rating: Float = 0f,
    override var attempts: Int = 0,
) : WithId<BloomAbilityId>, Rating

@Embeddable
data class SkillLevelId(val userId: UUID, val skillId: UUID, @Enumerated(EnumType.STRING) val bloomLevel: BloomLevel) : Serializable

/** Exists once the user has answered an item with this skill and level. */
@Entity
@Table(name = "skill_level", schema = "skilllevel")
class SkillLevelEntity(@EmbeddedId override val id: SkillLevelId, var value: Float = 0f) : WithId<SkillLevelId>

@Entity
@Table(name = "skill_level_log", schema = "skilllevel")
class SkillLevelLogEntity(
    val userId: UUID,
    val skillId: UUID,
    @Enumerated(EnumType.STRING) val bloomLevel: BloomLevel,
    val date: OffsetDateTime,
    val oldValue: Float,
    val newValue: Float,
    /** Null once the item has been deleted. */
    val itemId: UUID?,
    val userResponse: Float,
    val predictedCorrectness: Float,
) : WithId<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override var id: Long? = null
}

interface ItemDifficultyRepository : MeitrexRepository<ItemDifficultyEntity, UUID> {
    /** Everybody answers the same items, so they are locked, always in the same order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ItemDifficultyEntity i where i.id in :ids order by i.id")
    fun findLocked(ids: Collection<UUID>): List<ItemDifficultyEntity>
}

interface SkillAbilityRepository : MeitrexRepository<SkillAbilityEntity, SkillAbilityId>

interface BloomAbilityRepository : MeitrexRepository<BloomAbilityEntity, BloomAbilityId> {
    @Query("select a from BloomAbilityEntity a where a.id.userId = :userId")
    fun findByUser(userId: UUID): List<BloomAbilityEntity>
}

interface SkillLevelRepository : MeitrexRepository<SkillLevelEntity, SkillLevelId> {
    @Query("select l from SkillLevelEntity l where l.id.userId = :userId and l.id.skillId in :skillIds")
    fun find(userId: UUID, skillIds: Collection<UUID>): List<SkillLevelEntity>
}

interface SkillLevelLogRepository : MeitrexRepository<SkillLevelLogEntity, Long> {
    /** Newest first. */
    fun findByUserIdAndSkillIdInOrderByIdDesc(userId: UUID, skillIds: Collection<UUID>): List<SkillLevelLogEntity>
}
