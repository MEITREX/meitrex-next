package de.unistuttgart.iste.meitrex.reward

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.DecimalSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.UUID

val REWARDS_ENABLED = BooleanSetting(
    "reward.enabled", "Reward scores",
    "Health, fitness, growth, strength and power, and the scoreboard. While this is off nothing is calculated; existing scores are kept.",
    default = true, overridableInCourse = true, public = true,
    globalOffWins = true,
)
val SCOREBOARD_ENABLED = BooleanSetting(
    "reward.scoreboard.enabled", "Scoreboard", "Whether members of a course can compare their power scores.",
    default = true, overridableInCourse = true, public = true,
    globalOffWins = true,
)
val HEALTH_DECREASE = DecimalSetting(
    "reward.health.decrease-per-day", "Health: loss per late day",
    "Points of health lost every day, for each content that is not done and each day since its suggested date.",
    default = 0.5, range = 0.0..100.0, overridableInCourse = true,
)
val HEALTH_MAX_DECREASE = DecimalSetting(
    "reward.health.max-decrease-per-day", "Health: largest loss per day", "Points of health a user can lose in one day (0 to 100).",
    default = 20.0, range = 0.0..100.0, overridableInCourse = true,
)
val FITNESS_DECREASE = DecimalSetting(
    "reward.fitness.decrease-per-day", "Fitness: loss per late day",
    "How strongly mistakes in the last attempt and days since a repetition was due lower the fitness while a content is due for repetition.",
    default = 2.0, range = 0.0..100.0, overridableInCourse = true,
)
val FITNESS_MAX_DECREASE = DecimalSetting(
    "reward.fitness.max-decrease-per-day", "Fitness: largest loss per day", "Points of fitness a user can lose in one day (0 to 100).",
    default = 20.0, range = 0.0..100.0, overridableInCourse = true,
)
val HEALTH_FITNESS_BONUS = DecimalSetting(
    "reward.power.health-fitness-bonus", "Power: bonus for health and fitness",
    "Share of growth and strength added to the power for full health, and again for full fitness. 0.1 adds up to 20 percent.",
    default = 0.1, range = 0.0..10.0, overridableInCourse = true,
)

@Configuration
class RewardConfiguration {
    @Bean
    fun rewardSettings() = SettingsContribution(
        REWARDS_ENABLED, SCOREBOARD_ENABLED,
        HEALTH_DECREASE, HEALTH_MAX_DECREASE, FITNESS_DECREASE, FITNESS_MAX_DECREASE, HEALTH_FITNESS_BONUS,
    )
}

internal fun SettingsService.scoreRules(courseId: UUID) = ScoreRules(
    healthDecreasePerDay = get(HEALTH_DECREASE, courseId),
    healthMaxDecrease = get(HEALTH_MAX_DECREASE, courseId),
    fitnessDecreasePerDay = get(FITNESS_DECREASE, courseId),
    fitnessMaxDecrease = get(FITNESS_MAX_DECREASE, courseId),
    healthFitnessBonus = get(HEALTH_FITNESS_BONUS, courseId),
)
