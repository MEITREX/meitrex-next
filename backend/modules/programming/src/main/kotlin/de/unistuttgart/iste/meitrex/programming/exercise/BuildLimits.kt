package de.unistuttgart.iste.meitrex.programming.exercise

import de.unistuttgart.iste.meitrex.generated.dto.BuildNetwork
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import de.unistuttgart.iste.meitrex.programming.ProgrammingSettings
import de.unistuttgart.iste.meitrex.programming.build.BuildConfig
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseEntity
import org.springframework.stereotype.Component

/** What this installation allows builds at present. Exercises keep their own values, so a raised limit gives them back. */
@Component
class BuildLimits(private val properties: ProgrammingProperties, private val settings: SettingsService, private val templates: LanguageTemplates) {
    fun maxSeconds() = settings.get(ProgrammingSettings.MAX_TIMEOUT)
    fun maxCpu() = settings.get(ProgrammingSettings.MAX_CPU)
    fun maxMemory() = settings.get(ProgrammingSettings.MAX_MEMORY)

    fun apply(config: BuildConfig) = config.copy(
        timeoutSeconds = config.timeoutSeconds.coerceAtMost(maxSeconds()),
        cpuMillis = config.cpuMillis.coerceAtMost(maxCpu()),
        memoryMb = config.memoryMb.coerceAtMost(maxMemory()),
    )

    /** Why the exercise cannot be built, in words for staff, or null. */
    fun problem(exercise: ExerciseEntity): String? {
        val image = exercise.buildImage
        val allowedImages = properties.builds.allowedImages
        return when {
            allowedImages.isNotEmpty() && templates.byId(exercise.languageTemplate)?.image != image && allowedImages.none { image.isWithin(it) } ->
                "Only these images, or images below these addresses, are allowed: ${allowedImages.joinToString()}"
            exercise.network != BuildNetwork.NONE && !(properties.builds.allowEgress && settings.get(ProgrammingSettings.EGRESS)) ->
                "Builds may not use the internet in this installation."
            else -> null
        }
    }
}

/** Whole parts only: "example.org/java" allows "example.org/java:25" and "example.org/java/gradle", but not "example.org/java-evil". */
internal fun String.isWithin(allowed: String) =
    this == allowed || startsWith(allowed) && (allowed.last() in SEPARATORS || this[allowed.length] in SEPARATORS)

private const val SEPARATORS = "/:@"
