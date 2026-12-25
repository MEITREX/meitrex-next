package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

val STAGES_IN_ORDER = BooleanSetting(
    key = "content.stages.inOrder",
    label = "Work on stages in order",
    description = "Students can open a stage only after they have finished the required contents of the stage before it.",
    default = true,
    overridableInCourse = true,
    public = true,
)

val REPETITION_ENABLED = BooleanSetting(
    key = "content.repetition.enabled",
    label = "Repeat learned contents",
    description = "Assessments with a learning interval become due again some time after a student has learned them.",
    default = true,
    overridableInCourse = true,
    public = true,
)

val REPETITION_MAX_INTERVAL = IntSetting(
    key = "content.repetition.maxIntervalDays",
    label = "Longest learning interval in days",
    description = "The interval grows with each success. It never gets longer than this.",
    default = 365,
    range = 1..3650,
    overridableInCourse = true,
)

@Configuration
class ContentSettings {
    @Bean
    fun contentSettingsContribution() = SettingsContribution(STAGES_IN_ORDER, REPETITION_ENABLED, REPETITION_MAX_INTERVAL)
}
