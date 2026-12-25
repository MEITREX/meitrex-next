package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.stereotype.Component
import java.util.UUID

/** [adaptive]: what the user gets follows their player type. */
class ActiveCourses(val ids: List<UUID>, val adaptive: Boolean)

/** Answers what is switched on: by administrators for everybody or one course, and by users for themselves. */
@Component
class Features(private val settings: SettingsService, private val users: UserApi, private val ai: AiApi) {
    fun isOn(feature: Feature, courseId: UUID? = null): Boolean =
        settings.get(GAMIFICATION, courseId) && settings.get(feature.switch, courseId) && (feature.requires?.let { isOn(it, courseId) } ?: true)

    fun isOnFor(userId: UUID, feature: Feature, courseId: UUID? = null) = isOn(feature, courseId) && !hasOptedOut(userId)

    fun isAnythingOnFor(userId: UUID, courseId: UUID? = null) = settings.get(GAMIFICATION, courseId) && !hasOptedOut(userId)

    fun require(userId: UUID, feature: Feature, courseId: UUID? = null) {
        if (!isOnFor(userId, feature, courseId)) throw FeatureDisabledException(feature.label)
    }

    fun optedOut(userIds: Collection<UUID>): Set<UUID> {
        if (userIds.isEmpty()) return emptySet()
        val ids = userIds.distinct()
        return ids.zip(users.settings(ids)).filter { it.second.gamification == Gamification.ALL_GAMIFICATION_DISABLED }.map { it.first }.toSet()
    }

    private fun hasOptedOut(userId: UUID) = userId in optedOut(listOf(userId))

    /** Adaptive is what users have until they choose something else. */
    private fun choiceOf(userId: UUID): Gamification = users.settings(listOf(userId)).single().gamification ?: ADAPTIVE

    private fun isAdaptive(choice: Gamification) = isOn(Feature.PLAYER_TYPES) && choice == ADAPTIVE

    fun isAdaptiveFor(userId: UUID): Boolean = isAdaptive(choiceOf(userId))

    /** In which of [courseIds] the feature is on for the user. Reads the user's choice only once. */
    fun coursesWith(feature: Feature, userId: UUID, courseIds: Collection<UUID>): ActiveCourses {
        val on = courseIds.distinct().filter { isOn(feature, it) }
        val choice = if (on.isEmpty()) Gamification.ALL_GAMIFICATION_DISABLED else choiceOf(userId)
        return if (choice == Gamification.ALL_GAMIFICATION_DISABLED) ActiveCourses(emptyList(), false) else ActiveCourses(on, isAdaptive(choice))
    }

    /** Whether users can make progress towards such a goal at all. */
    fun allow(goal: GoalType, courseId: UUID): Boolean =
        (goal.feature == null || isOn(goal.feature, courseId)) && (goal != GoalType.TUTOR_QUESTIONS || ai.enabled)

    private companion object {
        val ADAPTIVE = Gamification.ADAPTIVE_GAMIFICATION_ENABLED
    }
}
