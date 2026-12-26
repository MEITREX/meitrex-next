package de.unistuttgart.iste.meitrex.user

import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.ChoiceSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.http.HttpClient
import java.time.Duration

/**
 * The client needs a service account with the role `view-users` of `realm-management`, and `manage-users` for
 * [deleteAccounts]. Not a data class: that would print the secret in toString.
 */
@ConfigurationProperties("meitrex.keycloak")
class KeycloakProperties(
    /** Address inside the deployment, without a trailing slash. */
    val serverUrl: String = "http://localhost:9009",
    val realm: String = "meitrex",
    val clientId: String = "meitrex-core",
    val clientSecret: String = "",
    /** How long names and roles may be out of date after a change in Keycloak. */
    val cacheFor: Duration = Duration.ofMinutes(10),
    /** How long names are still used after that while Keycloak does not answer. */
    val keepFor: Duration = Duration.ofHours(1),
    /** Deletes the account in Keycloak too when a user is deleted. Off: the account stays, only the data goes. */
    val deleteAccounts: Boolean = false,
)

val DEFAULT_GAMIFICATION = ChoiceSetting(
    "user.default-gamification", "Gamification until users choose themselves",
    "How gamification behaves for everybody, new or not, until they choose themselves.",
    default = Gamification.ADAPTIVE_GAMIFICATION_ENABLED, entries = Gamification.entries,
)
val DEFAULT_GAMIFICATION_NOTIFICATIONS = BooleanSetting(
    "user.default-notifications-gamification", "Gamification notifications until users choose themselves",
    "Whether users who skipped the player type survey are reminded of it until they choose themselves.", default = true,
)
val DEFAULT_LECTURE_NOTIFICATIONS = BooleanSetting(
    "user.default-notifications-lecture", "Lecture notifications until users choose themselves",
    "Whether users are notified about new contents of their courses until they choose themselves.", default = true,
)
val DEFAULT_MENTION_NOTIFICATIONS = BooleanSetting(
    "user.default-notifications-mention", "Mention notifications until users choose themselves",
    "Whether users are notified when somebody mentions them in a forum until they choose themselves.", default = true,
)
val DEFAULT_REPLY_NOTIFICATIONS = BooleanSetting(
    "user.default-notifications-reply", "Answer notifications until users choose themselves",
    "Whether users are notified about answers to their posts in a forum until they choose themselves.", default = true,
)
val DEFAULT_GRADE_NOTIFICATIONS = BooleanSetting(
    "user.default-notifications-grade", "Grade notifications until users choose themselves",
    "Whether users are notified about new and changed grades until they choose themselves.", default = true,
)

val SELF_DELETION = BooleanSetting(
    "user.self-deletion", "Users may delete their account",
    "Lets users delete their account with all data in their settings, at once. While this is off, they have to ask an administrator.",
    default = false, public = true,
)
val MISSING_ACCOUNTS_ENABLED = BooleanSetting(
    "user.missing-accounts.enabled", "Delete data of missing accounts",
    "Whether the data of users is deleted some time after their account has disappeared from Keycloak.", default = true,
)
val MISSING_ACCOUNTS_KEEP_DAYS = IntSetting(
    "user.missing-accounts.keep-days", "Days until the data of a missing account is deleted",
    "If the account comes back before that, everything is still there. 0 deletes the data the next night.", default = 30, range = 0..3650,
)
val MISSING_ACCOUNTS_LIMIT = IntSetting(
    "user.missing-accounts.limit-percent", "Missing accounts in one night, in percent",
    "If more accounts than this disappear at once, and more than $MISSING_ACCOUNTS_TOLERATED, the user directory is probably out of order: " +
        "nothing is deleted then. Raise it for a night after removing many accounts on purpose; 100 means no limit.",
    default = 10, range = 1..100,
)

/** So many accounts may disappear in one night, however few there are. */
internal const val MISSING_ACCOUNTS_TOLERATED = 10

@Configuration
@EnableConfigurationProperties(KeycloakProperties::class)
class UserConfiguration {
    @Bean
    fun userModuleSettings() = SettingsContribution(
        DEFAULT_GAMIFICATION, DEFAULT_GAMIFICATION_NOTIFICATIONS, DEFAULT_LECTURE_NOTIFICATIONS,
        DEFAULT_MENTION_NOTIFICATIONS, DEFAULT_REPLY_NOTIFICATIONS, DEFAULT_GRADE_NOTIFICATIONS,
        SELF_DELETION, MISSING_ACCOUNTS_ENABLED, MISSING_ACCOUNTS_KEEP_DAYS, MISSING_ACCOUNTS_LIMIT,
    )
}

internal fun httpClient(): RestClient.Builder {
    val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()
    return RestClient.builder().requestFactory(JdkClientHttpRequestFactory(client).apply { setReadTimeout(Duration.ofSeconds(10)) })
}
