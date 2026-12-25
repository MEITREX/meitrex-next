package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.ComputedPublicSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.TextSetting
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.nio.file.Path
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

@ConfigurationProperties("meitrex.programming")
data class ProgrammingProperties(
    /** False: no git server, no build agents, no programming exercises. */
    val enabled: Boolean = true,
    /** Address under which git clients and EduIDE reach `/git`, without a trailing slash. */
    val publicUrl: String = "http://localhost:8080",
    /** Folder on a volume that keeps the git repositories. */
    val repositoriesPath: Path = Path.of("data/git"),
    /** Signs git tokens. At least 32 random bytes, base64. A new key makes every token invalid. */
    val tokenKey: String = "",
    /** Shared with the build agents. Without it no agent can sign in. */
    val agentSecret: String = "",
    /** Directory with further language templates, laid out like the built-in ones. */
    val templatesDir: Path? = null,
    /** Whether this process does the regular work: takes over lost builds, releases results, removes old logs and tokens. */
    val maintenance: Boolean = true,
    /** Space on the volume for all repositories of one student together. */
    val studentQuotaMb: Long = 1024,
    val builds: Builds = Builds(),
    val eduide: EduIde = EduIde(),
) {
    init {
        if (enabled && eduide.enabled) {
            require(eduide.url.startsWith("https://") || eduide.url.startsWith("http://")) { "meitrex.programming.eduide.url must be the address of EduIDE" }
            require(publicUrl.startsWith("https://")) { "EduIDE clones only over https, so meitrex.programming.public-url must start with https://" }
        }
    }

    data class Builds(
        /** Whether staff may allow the internet for the builds of an exercise. */
        val allowEgress: Boolean = false,
        /** Prefixes of images that course administrators may enter; empty allows any. */
        val allowedImages: List<String> = emptyList(),
        /** A build whose agent has been silent for this long is given to another one. */
        val leaseSeconds: Long = 60,
        /** How long the answer to an agent waits for a new build. */
        val claimWaitSeconds: Long = 20,
    )

    data class EduIde(
        val enabled: Boolean = false,
        /** Address of EduIDE. */
        val url: String = "",
        /** Passed on to EduIDE as `persistence`: how it keeps a workspace. */
        val persistence: String = "volume",
        /** Language template to EduIDE template. Hyphens and case in the keys do not matter, so environment variables work. */
        val templates: Map<String, String> = emptyMap(),
    )
}

object ProgrammingSettings {
    val ENABLED = BooleanSetting(
        "programming.enabled", "Programming exercises", "Course administrators can create programming exercises.",
        default = true, overridableInCourse = true, globalOffWins = true,
    )
    val IDE = BooleanSetting(
        "programming.ide.enabled", "Browser IDE", "Students can open programming exercises in EduIDE, if this installation has one.",
        default = true, overridableInCourse = true, globalOffWins = true,
    )
    val LANGUAGES = TextSetting(
        "programming.languages", "Languages", "Ids of the language templates to offer, separated by commas. Empty offers all.",
    )
    val EGRESS = BooleanSetting(
        "programming.builds.internet", "Builds may use the internet",
        "Course administrators may allow it per exercise. Works only if the deployment permits it as well.", default = false,
    )
    val MAX_TIMEOUT = IntSetting("programming.builds.max_seconds", "Longest build (seconds)", "Limit for all phases of a build together.", 600, 10..3600)
    val MAX_MEMORY = IntSetting("programming.builds.max_memory", "Most memory of a build (MiB)", "Limit that an exercise can request.", 4096, 64..65536)
    val MAX_CPU = IntSetting("programming.builds.max_cpu", "Most CPU of a build (thousandths of a core)", "Limit that an exercise can request.", 4000, 100..64000)
    val LOG_DAYS = IntSetting("programming.builds.log_days", "Keep build logs (days)", "Older logs are deleted. Results stay.", 180, 1..3650)
}

@Configuration
@EnableConfigurationProperties(ProgrammingProperties::class)
class ProgrammingConfiguration {
    @Bean
    fun programmingSettings() = with(ProgrammingSettings) {
        SettingsContribution(ENABLED, IDE, LANGUAGES, EGRESS, MAX_TIMEOUT, MAX_MEMORY, MAX_CPU, LOG_DAYS)
    }
}

@Component
class ProgrammingAvailable(private val properties: ProgrammingProperties, private val settings: SettingsService) : ComputedPublicSetting {
    override val key = "programming.available"
    override fun value(courseId: UUID?): Any = properties.enabled && settings.get(ProgrammingSettings.ENABLED, courseId)
}

@Component
class IdeAvailable(private val properties: ProgrammingProperties, private val settings: SettingsService) : ComputedPublicSetting {
    override val key = "programming.ide.available"
    override fun value(courseId: UUID?): Any = isOn(courseId)

    fun isOn(courseId: UUID?) = properties.enabled && properties.eduide.enabled && settings.get(ProgrammingSettings.IDE, courseId)
}

val json: JsonMapper = jacksonMapperBuilder().build()

/** Postgres keeps microseconds; without this a value changes when it is read back. */
internal fun now(): OffsetDateTime = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS)

internal fun afterCommit(action: () -> Unit) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) return action()
    TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
        override fun afterCommit() = action()
    })
}
