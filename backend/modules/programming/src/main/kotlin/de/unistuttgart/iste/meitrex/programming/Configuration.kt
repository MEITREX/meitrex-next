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
import java.net.URI
import java.nio.file.Path
import java.time.Duration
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
    val git: Git = Git(),
    val builds: Builds = Builds(),
    val eduide: EduIde = EduIde(),
) {
    init {
        if (enabled && eduide.enabled) {
            // the launch token rides in the fragment; a page fetched over plain http could be swapped on the way and read it
            val address = URI(eduide.url)
            require(address.scheme == "https" || address.scheme == "http" && address.host == "localhost") {
                "meitrex.programming.eduide.url must be an https address of EduIDE (http://localhost is allowed only for development)"
            }
            require(publicUrl.startsWith("https://")) { "EduIDE clones only over https, so meitrex.programming.public-url must start with https://" }
        }
    }

    data class Git(
        /** Largest push. The proxy in front of `/git` must let as much through. */
        val maxPushMb: Int = 100,
        /** Memory that one push may need while it is unpacked. All pushes together get a quarter of the memory of the process. */
        val pushMemoryMb: Int = 200,
        /** Files and directories of a repository. */
        val maxFiles: Int = 20_000,
        /** All files of a student's repository together. Every build copies them, so they must fit into the workspace of the build agent. */
        val maxContentMb: Int = 200,
        /** The same for the repositories of the lecturers: template, solution and tests. */
        val maxStaffContentMb: Int = 500,
        /** A git client that has been silent for this long is disconnected. */
        val timeout: Duration = Duration.ofSeconds(120),
        /** Days until a clone address that a student copied expires. The page then shows a new one. Holds for new addresses. */
        val studentTokenDays: Long = 180,
        /** The same for lecturers. Shorter, because theirs open more. */
        val staffTokenDays: Long = 90,
        /** The same for the address that EduIDE gets. It stays in the workspace, so it is the shortest. */
        val ideTokenDays: Long = 30,
    ) {
        init {
            // one that lasts for less than two days is replaced, so a shorter time would make a new one with each view of the page
            require(minOf(studentTokenDays, staffTokenDays, ideTokenDays) >= 3) { "The token days below meitrex.programming.git must be at least 3" }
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
        /** Most of a log that is stored for students, in KB. The rest is cut off. */
        val studentLogKb: Int = 256,
        /** The same for the log that lecturers see. */
        val staffLogKb: Int = 2048,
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
    val KEPT_LOGS = IntSetting(
        "programming.builds.kept_logs", "Keep build logs (hand-ins)",
        "For each student and exercise, the logs of this many newest hand-ins are kept, and that of the best one. Others are deleted at night. Results stay.",
        20, 1..10_000, zeroMeansNoLimit = true,
    )
    val PUSHES_PER_MINUTE = IntSetting(
        "programming.repositories.pushes_per_minute", "Pushes per minute",
        "Of one student to one exercise. Further ones are refused with the advice to wait a minute. This stops scripts that push in a loop.",
        10, 1..1000, zeroMeansNoLimit = true,
    )
    val PUSHES_PER_DAY = IntSetting(
        "programming.repositories.pushes_per_day", "Pushes per day",
        "Of one student to one exercise in 24 hours, since each push is built. Further ones are refused until the next day.",
        300, 5..100_000, zeroMeansNoLimit = true,
    )
    val STUDENT_SPACE = IntSetting(
        "programming.repositories.student_mb", "Space for the repositories of a student (MiB)",
        "For all exercises together. When it is used up, pushes are refused. Compare it with the size of the volume.", 1024, 10..1_048_576,
    )
    val STAFF_SPACE = IntSetting(
        "programming.repositories.staff_mb", "Space for a repository of lecturers (MiB)",
        "For each template, solution and test repository. When it is used up, pushes are refused.", 1024, 10..1_048_576,
    )
    val MAX_FILE = IntSetting(
        "programming.repositories.max_file_mb", "Largest file in a repository (MiB)", "A push with a larger file is refused.", 10, 1..50,
    )
}

@Configuration
@EnableConfigurationProperties(ProgrammingProperties::class)
class ProgrammingConfiguration {
    @Bean
    fun programmingSettings() = with(ProgrammingSettings) {
        SettingsContribution(
            ENABLED, IDE, LANGUAGES, EGRESS, MAX_TIMEOUT, MAX_MEMORY, MAX_CPU, LOG_DAYS, KEPT_LOGS,
            PUSHES_PER_MINUTE, PUSHES_PER_DAY, STUDENT_SPACE, STAFF_SPACE, MAX_FILE,
        )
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
