package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AchievementCompletedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Achievement
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

/** An achievement every course has. The frontend finds the image by [name]. */
data class CatalogueAchievement(val id: String, val name: String, val needsAllGoals: Boolean, val goals: List<Goal>) {
    /** One with a single countable goal is followed by harder ones once it is completed. */
    val hasFollowUps = goals.size == 1 && goals.single().type.countable

    /** Users complete it in each of their courses by the same activity, so it is paid only once. */
    val isSameInEveryCourse = goals.none { it.type.perCourse }

    fun nameAt(tier: Int) = if (tier == 1) name else "$name $tier"

    fun goalsAt(tier: Int): List<Goal> = generateSequence(goals) { easier -> easier.map { it.copy(required = it.required * 3) } }.elementAt(tier - 1)

    fun describeAt(tier: Int): String = goalsAt(tier).map { it.describe().removeSuffix(".") }
        .reduce { all, next -> all + (if (needsAllGoals) " and " else " or ") + next.replaceFirstChar(Char::lowercase) } + "."

    fun isReached(tier: Int, counts: List<Int>): Boolean {
        val reached = goalsAt(tier).zip(counts) { goal, count -> count >= goal.required }
        return if (needsAllGoals) reached.all { it } else reached.any { it }
    }
}

@Component
class AchievementCatalogue {
    val achievements: List<CatalogueAchievement> = readCatalogue("achievements")
}

@Entity
@Table(name = "achievement_progress", schema = "gamification")
class AchievementProgressEntity(
    val userId: UUID,
    val courseId: UUID,
    val achievement: String,
    /** 1 for the achievement of the catalogue, 2 for the first follow-up and so on. */
    val tier: Int,
    /** One count for each goal. */
    var counts: List<Int>,
    val startedAt: OffsetDateTime? = OffsetDateTime.now(),
    var completedAt: OffsetDateTime? = null,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID>

interface AchievementProgressRepository : MeitrexRepository<AchievementProgressEntity, UUID> {
    fun findByUserId(userId: UUID): List<AchievementProgressEntity>

    fun findByUserIdAndCourseIdIn(userId: UUID, courseIds: Collection<UUID>): List<AchievementProgressEntity>
}

@Service
@Transactional
class AchievementService(
    private val catalogue: AchievementCatalogue,
    private val repository: AchievementProgressRepository,
    private val players: Players,
    private val courses: CourseApi,
    private val features: Features,
    private val settings: SettingsService,
    private val events: DomainEvents,
) {
    @Transactional(readOnly = true)
    fun inCourse(userId: UUID, courseId: UUID): List<Achievement> =
        if (features.isOnFor(userId, Feature.ACHIEVEMENTS, courseId)) {
            list(userId, courseId, repository.findByUserIdAndCourseIdIn(userId, listOf(courseId)))
        } else {
            emptyList()
        }

    /** The achievements in all courses of the user, including courses they have left. */
    @Transactional(readOnly = true)
    fun ofUser(userId: UUID): List<Achievement> {
        val progress = repository.findByUserId(userId)
        return inCourses(userId, coursesOf(userId) + progress.map { it.courseId }, progress)
    }

    /** What others may see: completed achievements in courses the user is in and that satisfy [visible], without counters. */
    @Transactional(readOnly = true)
    fun completedBy(userId: UUID, visible: (UUID) -> Boolean): List<Achievement> =
        inCourses(userId, coursesOf(userId).filter(visible), repository.findByUserId(userId)).filter { it.completed }
            .map { it.copy(trackingStartTime = null, requiredCount = null, completedCount = null) }

    private fun coursesOf(userId: UUID) = courses.membershipsOfUser(userId).map { it.courseId }

    private fun inCourses(userId: UUID, courseIds: List<UUID>, progress: List<AchievementProgressEntity>): List<Achievement> {
        if (userId in features.optedOut(listOf(userId))) return emptyList()
        val byCourse = progress.groupBy { it.courseId }
        return courseIds.distinct().filter { features.isOn(Feature.ACHIEVEMENTS, it) }.flatMap { list(userId, it, byCourse[it].orEmpty()) }
    }

    private fun list(userId: UUID, courseId: UUID, progress: List<AchievementProgressEntity>): List<Achievement> =
        catalogue.achievements.flatMap { achievement ->
            val tiers = progress.filter { it.achievement == achievement.id }.sortedBy { it.tier }
            val open = current(achievement, tiers, userId, courseId, started = null).takeIf { isAvailable(achievement, courseId) }
            (tiers.filter { it.completedAt != null } + listOfNotNull(open)).map { it.toDto(achievement) }
        }

    /** What the user is working on now, which may not have been stored yet; null after the last follow-up. */
    private fun current(
        achievement: CatalogueAchievement,
        tiers: List<AchievementProgressEntity>,
        userId: UUID,
        courseId: UUID,
        started: OffsetDateTime?,
    ): AchievementProgressEntity? {
        val latest = tiers.maxByOrNull { it.tier }
            ?: return AchievementProgressEntity(userId, courseId, achievement.id, 1, achievement.goals.map { 0 }, started)
        return when {
            latest.completedAt == null -> latest
            achievement.hasFollowUps && latest.tier <= settings.get(ACHIEVEMENT_FOLLOW_UPS) ->
                AchievementProgressEntity(userId, courseId, achievement.id, latest.tier + 1, latest.counts, started)
            else -> null
        }
    }

    private fun isAvailable(achievement: CatalogueAchievement, courseId: UUID) = achievement.goals.map { features.allow(it.type, courseId) }
        .let { if (achievement.needsAllGoals) it.all { on -> on } else it.any { on -> on } }

    fun advance(player: PlayerEntity, courseIds: List<UUID>, activity: Activity) {
        val candidates = catalogue.achievements.filter { achievement -> achievement.goals.any { it.type == activity.type } }
        val active = courseIds.filter { features.isOn(Feature.ACHIEVEMENTS, it) }
        if (candidates.isEmpty() || active.isEmpty()) return
        val progress = repository.findByUserIdAndCourseIdIn(player.id, active).groupBy { it.courseId to it.achievement }
        for (courseId in active) {
            for (achievement in candidates.filter { isAvailable(it, courseId) }) {
                val current = current(achievement, progress[courseId to achievement.id].orEmpty(), player.id, courseId, OffsetDateTime.now()) ?: continue
                val counts = achievement.goalsAt(current.tier).zip(current.counts) { goal, count -> goal.advance(count, activity) }
                if (counts == current.counts) continue
                current.counts = counts
                if (achievement.isReached(current.tier, counts)) complete(player, achievement, current)
                repository.save(current)
            }
        }
    }

    private fun complete(player: PlayerEntity, achievement: CatalogueAchievement, progress: AchievementProgressEntity) {
        progress.completedAt = OffsetDateTime.now()
        val isPaid = if (achievement.isSameInEveryCourse) {
            players.isFirst(player, "achievement:${achievement.id}:${progress.tier}", courseId = null)
        } else {
            players.earnsIn(player, progress.courseId)
        }
        if (isPaid) {
            players.addCoins(player, settings.get(ACHIEVEMENT_COINS))
            players.addXp(player, XpCause.ACHIEVEMENT, progress.courseId)
        }
        events.publish(AchievementCompletedEvent(progress.courseId, player.id, progress.achievementId))
    }

    private val AchievementProgressEntity.achievementId get() = derivedId("achievement", userId, courseId, achievement, tier)

    private fun AchievementProgressEntity.toDto(definition: CatalogueAchievement): Achievement {
        val countable = definition.goals.singleOrNull()?.type?.countable == true
        return Achievement(
            id = achievementId,
            name = definition.nameAt(tier),
            imageUrl = "",
            adaptive = tier > 1,
            courseId = courseId,
            userId = userId,
            trackingStartTime = startedAt,
            trackingEndTime = completedAt,
            requiredCount = if (countable) definition.goalsAt(tier).single().required else null,
            completedCount = if (countable) counts.single() else null,
            completed = completedAt != null,
            description = definition.describeAt(tier),
        )
    }
}
