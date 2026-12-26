package de.unistuttgart.iste.meitrex.notification

import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.MultiChoiceSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

val SOURCES = MultiChoiceSetting(
    "notification.sources",
    "Notifications users may get",
    "What the bell may tell users. They can switch off for themselves what is allowed here.",
    default = ServerSource.entries.toSet(),
    entries = ServerSource.entries,
    overridableInCourse = true,
)

val RETENTION_DAYS = IntSetting(
    "notification.retention-days",
    "Keep notifications for (days)",
    "Older notifications are deleted every night, read or not.",
    default = 365,
    range = 1..3650,
)

@Configuration
class NotificationSettings {
    @Bean
    fun notificationSettingsContribution() = SettingsContribution(SOURCES, RETENTION_DAYS)
}
