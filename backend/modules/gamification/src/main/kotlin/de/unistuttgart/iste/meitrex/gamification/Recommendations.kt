package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.generated.dto.GamificationCategory
import de.unistuttgart.iste.meitrex.generated.dto.GamificationCategoryRecommendation
import de.unistuttgart.iste.meitrex.generated.dto.PlayerType
import de.unistuttgart.iste.meitrex.generated.dto.RecommendationUserFeedback
import de.unistuttgart.iste.meitrex.generated.dto.WidgetSettings
import de.unistuttgart.iste.meitrex.generated.dto.WidgetSettingsInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Embeddable
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.MapKeyColumn
import jakarta.persistence.MapKeyEnumerated
import jakarta.persistence.Table
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.pow

/** How well each category of gamification suits a user: at first by player type, later adjusted by their feedback. */
@Entity
@Table(name = "category_profile", schema = "gamification")
class CategoryProfileEntity(
    @Id
    @Column(name = "user_id")
    override val id: UUID,
) : WithId<UUID> {
    @ElementCollection
    @CollectionTable(name = "category_score", schema = "gamification", joinColumns = [JoinColumn(name = "user_id")])
    @MapKeyColumn(name = "category")
    @MapKeyEnumerated(EnumType.STRING)
    val scores: MutableMap<GamificationCategory, CategoryScore> = mutableMapOf()
}

@Embeddable
class CategoryScore(
    /** Share of all recommendations; those of a user add up to 1. */
    var score: Double,
    var adjustedAt: OffsetDateTime,
    /** Days after [adjustedAt] until the user is asked for feedback again. */
    var feedbackAfterDays: Int,
)

enum class RecommendationPurpose { WIDGET, DAILY_QUEST }

/** How often each category has been recommended to a user in a course, and the widgets recommended at the moment. */
@Entity
@Table(name = "recommendation", schema = "gamification")
class RecommendationEntity(
    val userId: UUID,
    val courseId: UUID,
    @Enumerated(EnumType.STRING)
    val purpose: RecommendationPurpose,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID> {
    @ElementCollection
    @CollectionTable(name = "recommendation_count", schema = "gamification", joinColumns = [JoinColumn(name = "recommendation_id")])
    @MapKeyColumn(name = "category")
    @MapKeyEnumerated(EnumType.STRING)
    @Column(name = "count")
    val counts: MutableMap<GamificationCategory, Int> = mutableMapOf()

    /** Names of [GamificationCategory]. */
    var widgets: List<String> = emptyList()
    var widgetsChosenAt: OffsetDateTime? = null
}

@Entity
@Table(name = "widget_settings", schema = "gamification")
class WidgetSettingsEntity(
    @Id
    @Column(name = "user_id")
    override val id: UUID,
    var numberOfRecommendations: Int = 2,
    /** In hours. */
    var refreshInterval: Int = 12,
) : WithId<UUID>

interface CategoryProfileRepository : MeitrexRepository<CategoryProfileEntity, UUID>

interface RecommendationRepository : MeitrexRepository<RecommendationEntity, UUID> {
    fun findByUserIdAndCourseIdInAndPurpose(userId: UUID, courseIds: Collection<UUID>, purpose: RecommendationPurpose): List<RecommendationEntity>
}

interface WidgetSettingsRepository : MeitrexRepository<WidgetSettingsEntity, UUID>

@Service
@Transactional
class RecommendationService(
    private val profiles: CategoryProfileRepository,
    private val repository: RecommendationRepository,
    private val widgetSettings: WidgetSettingsRepository,
    private val playerTypes: PlayerTypeRepository,
    private val players: Players,
    private val features: Features,
    private val settings: SettingsService,
) {
    /**
     * Chooses one of [allowed] so that over time the user gets every category as often as it suits them, or equally often
     * unless [adaptive], and remembers the choice. The caller holds the lock on the player.
     */
    fun next(
        userId: UUID,
        courseId: UUID,
        purpose: RecommendationPurpose,
        allowed: Set<GamificationCategory>,
        adaptive: Boolean,
    ): GamificationCategory? {
        val history = repository.findByUserIdAndCourseIdInAndPurpose(userId, listOf(courseId), purpose).singleOrNull()
            ?: repository.save(RecommendationEntity(userId, courseId, purpose))
        val scores = if (adaptive) profile(userId).scores.mapValues { it.value.score } else NEUTRAL_SCORES
        return mostWanted(scores, history.counts, allowed)?.also { history.counts.merge(it, 1, Int::plus) }
    }

    fun widgets(userId: UUID, courseIds: Collection<UUID>): Map<UUID, List<GamificationCategoryRecommendation>> {
        val chosen = settingsOf(userId)
        if (chosen.numberOfRecommendations == 0) return emptyMap()
        val active = features.coursesWith(Feature.PLAYER_TYPES, userId, courseIds)
        if (active.ids.isEmpty()) return emptyMap()
        val now = OffsetDateTime.now()
        fun current() = repository.findByUserIdAndCourseIdInAndPurpose(userId, active.ids, RecommendationPurpose.WIDGET)
            .filter { it.widgetsChosenAt?.let { at -> slot(at, chosen) == slot(now, chosen) } ?: false }.associateBy { it.courseId }

        var byCourse = current()
        if (byCourse.size < active.ids.size) {
            players.lock(userId)
            byCourse = current() // another request may have been faster
            active.ids.filter { it !in byCourse }.forEach { chooseWidgets(userId, it, chosen.numberOfRecommendations, now, active.adaptive) }
            byCourse = current()
        }
        val profile = if (active.adaptive) profiles.findById(userId).orElse(null) else null
        return byCourse.mapValues { (courseId, recommendation) ->
            // a kind of gamification may have been switched off since
            recommendation.widgets.map(GamificationCategory::valueOf).filter { hasWidget(it, courseId) }.map { category ->
                val score = profile?.scores?.get(category)
                GamificationCategoryRecommendation(category, score != null && score.adjustedAt.plusDays(score.feedbackAfterDays.toLong()) < now)
            }
        }
    }

    private fun chooseWidgets(userId: UUID, courseId: UUID, number: Int, now: OffsetDateTime, adaptive: Boolean) {
        val available = GamificationCategory.entries.filter { hasWidget(it, courseId) }.toMutableSet()
        val widgets = generateSequence { next(userId, courseId, RecommendationPurpose.WIDGET, available, adaptive)?.also { available -= it } }.take(number).toList()
        val recommendation = repository.findByUserIdAndCourseIdInAndPurpose(userId, listOf(courseId), RecommendationPurpose.WIDGET).singleOrNull()
            ?: repository.save(RecommendationEntity(userId, courseId, RecommendationPurpose.WIDGET))
        recommendation.widgets = widgets.map { it.name }
        recommendation.widgetsChosenAt = now
    }

    /** Recommendations change at fixed hours: every 12 hours means at midnight and at noon. */
    private fun slot(time: OffsetDateTime, chosen: WidgetSettings): Long =
        Math.floorDiv(time.onServerClock().toEpochSecond(ZoneOffset.UTC), chosen.recommendationRefreshInterval * 3600L)

    private fun hasWidget(category: GamificationCategory, courseId: UUID): Boolean = when (category) {
        GamificationCategory.PROGRESSION -> Feature.XP
        GamificationCategory.SOCIALIZATION -> Feature.LEADERBOARDS
        GamificationCategory.INCENTIVE -> Feature.ACHIEVEMENTS
        GamificationCategory.RISK_REWARD -> Feature.LOTTERY
        GamificationCategory.CUSTOMIZATION -> Feature.ITEMS
        GamificationCategory.IMMERSION -> Feature.TUTOR_WIDGET
        GamificationCategory.ALTRUISM, GamificationCategory.ASSISTANCE -> null // forum widgets
    }?.let { features.isOn(it, courseId) } ?: true

    fun giveFeedback(userId: UUID, category: GamificationCategory, feedback: RecommendationUserFeedback) {
        features.require(userId, Feature.PLAYER_TYPES)
        if (!features.isAdaptiveFor(userId)) return
        players.lock(userId)
        val scores = profile(userId).scores
        val rated = scores.getValue(category)
        val factor = if (feedback == RecommendationUserFeedback.JUST_RIGHT) FEEDBACK_BACKOFF else 1 / FEEDBACK_BACKOFF
        val shortest = settings.get(FEEDBACK_MIN_DAYS)
        rated.feedbackAfterDays = ceil(rated.feedbackAfterDays * factor).toInt().coerceIn(shortest, maxOf(shortest, settings.get(FEEDBACK_MAX_DAYS)))
        rated.adjustedAt = OffsetDateTime.now()
        rated.score = when (feedback) {
            RecommendationUserFeedback.MORE_OFTEN -> rated.score + FEEDBACK_STRENGTH
            RecommendationUserFeedback.LESS_OFTEN -> maxOf(rated.score - FEEDBACK_STRENGTH, 0.0)
            RecommendationUserFeedback.JUST_RIGHT -> rated.score
        }
        val sum = scores.values.sumOf { it.score }
        scores.values.forEach { it.score /= sum }
    }

    /** Starts over from the player type, after the user has answered the survey. */
    fun reset(userId: UUID) = profiles.findById(userId).ifPresent {
        profiles.delete(it)
        profiles.flush()
    }

    private fun profile(userId: UUID): CategoryProfileEntity = profiles.findById(userId).orElseGet {
        val scores = playerTypes.findById(userId).map { categoryScores(it.percentages) }.orElse(NEUTRAL_SCORES)
        val now = OffsetDateTime.now()
        profiles.save(CategoryProfileEntity(userId).apply {
            scores.forEach { (category, score) -> this.scores[category] = CategoryScore(score, now, settings.get(FEEDBACK_MIN_DAYS)) }
        })
    }

    @Transactional(readOnly = true)
    fun settingsOf(userId: UUID): WidgetSettings = widgetSettings.findById(userId).orElseGet { WidgetSettingsEntity(userId) }.toDto()

    fun changeSettings(userId: UUID, input: WidgetSettingsInput): WidgetSettings {
        features.require(userId, Feature.PLAYER_TYPES)
        if (input.numberOfRecommendations !in 0..GamificationCategory.entries.size) {
            throw InvalidInputException("The number of recommendations must be between 0 and ${GamificationCategory.entries.size}.")
        }
        if (input.recommendationRefreshInterval !in 1..MAX_REFRESH_HOURS) {
            throw InvalidInputException("The refresh interval must be between 1 and $MAX_REFRESH_HOURS hours.")
        }
        return widgetSettings.save(WidgetSettingsEntity(userId, input.numberOfRecommendations, input.recommendationRefreshInterval)).toDto()
    }

    private fun WidgetSettingsEntity.toDto() = WidgetSettings(numberOfRecommendations, refreshInterval)

    private companion object {
        const val FEEDBACK_STRENGTH = 0.05
        const val FEEDBACK_BACKOFF = 1.5
        const val MAX_REFRESH_HOURS = 168
    }
}

/** Below this share a category would never be tried again. */
private const val MIN_SHARE = 0.05

/** The category furthest behind the share of recommendations it should have had by now. */
fun mostWanted(scores: Map<GamificationCategory, Double>, counts: Map<GamificationCategory, Int>, allowed: Set<GamificationCategory>): GamificationCategory? {
    val shares = withMinimumShare(scores)
    val total = counts.values.sum() + 1
    return allowed.maxByOrNull { total * shares.getValue(it) - (counts[it] ?: 0) }
}

/** Raises every share to [MIN_SHARE], at the expense of the larger ones. */
fun withMinimumShare(scores: Map<GamificationCategory, Double>): Map<GamificationCategory, Double> {
    val raised = mutableSetOf<GamificationCategory>()
    var shares = scores
    while (true) {
        val low = shares.filterValues { it < MIN_SHARE }.keys - raised
        if (low.isEmpty()) return shares
        raised += low
        val left = 1 - raised.size * MIN_SHARE
        val sum = scores.filterKeys { it !in raised }.values.sum()
        shares = scores.mapValues { (category, score) -> if (category in raised) MIN_SHARE else score / sum * left }
    }
}

/**
 * Translates player types, from 0 to 100, to shares of the categories. What counts is how far a type is above or below the
 * user's own mean: most people agree with most statements of the survey, but only the differences say what they prefer.
 */
fun categoryScores(percentages: Map<PlayerType, Double>): Map<GamificationCategory, Double> {
    val mean = percentages.values.average()
    val raw = CORRELATIONS.mapValues { (_, row) ->
        (1 + CORRELATION_COLUMNS.zip(row) { type, correlation -> (percentages.getValue(type) - mean) / 100 * correlation }.sum()).pow(2)
    }
    val total = raw.values.sum()
    return raw.mapValues { it.value / total }
}

private val CORRELATION_COLUMNS = listOf(
    PlayerType.FREE_SPIRIT, PlayerType.PHILANTHROPIST, PlayerType.ACHIEVER, PlayerType.PLAYER, PlayerType.SOCIALISER, PlayerType.DISRUPTOR,
)

/** How strongly each category appeals to each player type of [CORRELATION_COLUMNS]. */
private val CORRELATIONS = mapOf(
    GamificationCategory.SOCIALIZATION to listOf(0.003, 0.104, 0.283, 0.263, 0.480, 0.125),
    GamificationCategory.ASSISTANCE to listOf(0.126, 0.112, -0.015, -0.016, 0.190, 0.025),
    GamificationCategory.IMMERSION to listOf(0.406, 0.170, 0.394, 0.053, 0.100, 0.165),
    GamificationCategory.RISK_REWARD to listOf(0.120, 0.084, 0.361, 0.247, 0.026, 0.183),
    GamificationCategory.CUSTOMIZATION to listOf(0.117, -0.019, -0.070, 0.130, -0.069, 0.006),
    GamificationCategory.PROGRESSION to listOf(0.013, 0.170, 0.186, 0.104, 0.072, 0.084),
    GamificationCategory.ALTRUISM to listOf(0.149, 0.377, 0.179, 0.143, 0.227, 0.093),
    GamificationCategory.INCENTIVE to listOf(0.030, 0.024, 0.056, 0.351, 0.103, 0.003),
)

/** For users without a player type. */
val NEUTRAL_SCORES: Map<GamificationCategory, Double> = GamificationCategory.entries.associateWith { 1.0 / GamificationCategory.entries.size }
