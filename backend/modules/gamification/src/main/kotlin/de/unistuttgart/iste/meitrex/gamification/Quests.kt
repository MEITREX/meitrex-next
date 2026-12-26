package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.generated.dto.Quest
import de.unistuttgart.iste.meitrex.generated.dto.QuestSet
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.CascadeType
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.min

/** The quests of one day. Only the latest set of a user in a course is kept. */
@Entity
@Table(name = "quest_set", schema = "gamification")
class QuestSetEntity(
    val userId: UUID,
    val courseId: UUID,
    val forDay: LocalDate,
    val rewardMultiplier: Double,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID> {
    @OneToMany(mappedBy = "questSet", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("position")
    val quests: MutableList<QuestEntity> = mutableListOf()
}

@Entity
@Table(name = "quest", schema = "gamification")
class QuestEntity(
    @ManyToOne(fetch = FetchType.LAZY)
    val questSet: QuestSetEntity,
    val position: Int,
    val name: String,
    val description: String,
    @Enumerated(EnumType.STRING)
    val goalType: GoalType,
    val requiredCount: Int,
    val targetId: UUID?,
    val rewardPoints: Int,
    var completedCount: Int = 0,
    var completedAt: OffsetDateTime? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID> {
    val goal: Goal get() = Goal(goalType, requiredCount, targetId = targetId)
}

interface QuestSetRepository : MeitrexRepository<QuestSetEntity, UUID> {
    fun findByUserIdAndCourseIdIn(userId: UUID, courseIds: Collection<UUID>): List<QuestSetEntity>
}

@Service
@Transactional
class QuestService(
    private val repository: QuestSetRepository,
    private val players: Players,
    private val generator: QuestGenerator,
    private val features: Features,
    private val settings: SettingsService,
) {
    /** Today's quests for those of [courseIds] that have quests; they are made up on the first call of the day. */
    fun daily(userId: UUID, courseIds: Collection<UUID>): Map<UUID, QuestSet> {
        val today = LocalDate.now()
        val active = features.coursesWith(Feature.QUESTS, userId, courseIds)
        if (active.ids.isEmpty()) return emptyMap()
        val byCourse = repository.findByUserIdAndCourseIdIn(userId, active.ids).filter { it.forDay == today }.associateBy { it.courseId }.toMutableMap()
        val missing = active.ids - byCourse.keys
        if (missing.isNotEmpty()) {
            val player = players.lock(userId)
            missing.forEach { byCourse[it] = createUnlessDone(player, it, today, active.adaptive) }
        }
        return byCourse.mapValues { it.value.toDto() }
    }

    /** Another request may have created the set before this one got the lock. */
    private fun createUnlessDone(player: PlayerEntity, courseId: UUID, today: LocalDate, adaptive: Boolean): QuestSetEntity {
        val userId = player.id
        val previous = repository.findByUserIdAndCourseIdIn(userId, listOf(courseId)).singleOrNull()
        if (previous?.forDay == today) return previous
        val multiplier = multiplierAfter(previous, today)
        if (previous != null) {
            repository.delete(previous)
            repository.flush()
        }
        val reward = if (players.earnsIn(player, courseId)) (settings.get(QUEST_COINS) * multiplier).toInt() else 0
        val set = QuestSetEntity(userId, courseId, today, multiplier)
        generator.generate(userId, courseId, settings.get(QUEST_COUNT, courseId), adaptive).forEachIndexed { index, draft ->
            set.quests += QuestEntity(set, index, draft.name, draft.description, draft.goal.type, draft.goal.required, draft.goal.targetId, reward)
        }
        return repository.save(set)
    }

    private fun multiplierAfter(previous: QuestSetEntity?, today: LocalDate): Double = when {
        previous == null || previous.forDay != today.minusDays(1) -> 1.0
        previous.quests.isEmpty() -> previous.rewardMultiplier // there was nothing to do
        previous.quests.all { it.completedAt != null } ->
            min(previous.rewardMultiplier + settings.get(QUEST_STREAK_BONUS), settings.get(QUEST_MAX_MULTIPLIER))
        else -> 1.0
    }

    fun advance(player: PlayerEntity, courseIds: List<UUID>, activity: Activity) {
        val active = courseIds.filter { features.isOn(Feature.QUESTS, it) }
        if (active.isEmpty()) return
        val today = LocalDate.now()
        val open = repository.findByUserIdAndCourseIdIn(player.id, active).filter { it.forDay == today }
            .flatMap { it.quests }.filter { it.completedAt == null }.sortedByDescending { it.rewardPoints }
        for (quest in open) {
            quest.completedCount = quest.goal.advance(quest.completedCount, activity)
            if (quest.completedCount >= quest.requiredCount) {
                quest.completedAt = OffsetDateTime.now()
                // one activity may complete quests in several courses, then the best paid one counts
                val isPaid = quest.rewardPoints > 0 && (quest.goalType.perCourse || players.isFirst(player, "quest:${quest.goalType}:$today", courseId = null))
                if (isPaid) players.addCoins(player, quest.rewardPoints)
            }
        }
    }

    private fun QuestSetEntity.toDto() = QuestSet(id!!, "Daily Quest Set for $forDay", forDay, quests.map { it.toDto(this) }, rewardMultiplier)

    private fun QuestEntity.toDto(set: QuestSetEntity): Quest {
        val start = set.forDay.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime()
        return Quest(
            id = id!!,
            name = name,
            rewardPoints = rewardPoints,
            courseId = set.courseId,
            userId = set.userId,
            trackingStartTime = start,
            trackingEndTime = set.forDay.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime().minusNanos(1000),
            requiredCount = requiredCount.takeIf { goalType.countable },
            completedCount = completedCount.takeIf { goalType.countable },
            completed = completedAt != null,
            description = description,
        )
    }
}
