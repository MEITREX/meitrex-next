package de.unistuttgart.iste.meitrex.assignment

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

@ConfigurationProperties("meitrex.assignment")
data class AssignmentProperties(val uml: Uml = Uml()) {
    data class Uml(
        /** Evaluations one replica runs at the same time. */
        val workers: Int = 2,
        val pollInterval: Duration = Duration.ofSeconds(2),
        /**
         * A replica that has not renewed its claim on an evaluation for this long counts as lost, and another one takes
         * over. Must be several times [pollInterval], because each poll renews the claims.
         */
        val lease: Duration = Duration.ofMinutes(10),
        val retryDelay: Duration = Duration.ofMinutes(1),
        val maxAttempts: Int = 3,
    )
}

val UML_AUTO_EVALUATION = BooleanSetting(
    "assignment.uml.auto-evaluation", "Evaluate UML solutions automatically",
    "Whether a language model grades submitted UML solutions. If not, or without AI, tutors grade them.",
    default = true, overridableInCourse = true, public = true,
)

val UML_AUTO_POINTS_PROVISIONAL = BooleanSetting(
    "assignment.uml.auto-points-provisional", "Automatic points of UML solutions are provisional",
    "Students see the points of the language model at once, but the exercise only counts as passed when a tutor has confirmed or " +
        "corrected them. Changing this does not affect solutions that are evaluated already.",
    default = false, overridableInCourse = true,
)

@Configuration
@EnableConfigurationProperties(AssignmentProperties::class)
class AssignmentConfiguration {
    @Bean
    fun assignmentSettings() = SettingsContribution(UML_AUTO_EVALUATION, UML_AUTO_POINTS_PROVISIONAL)
}
