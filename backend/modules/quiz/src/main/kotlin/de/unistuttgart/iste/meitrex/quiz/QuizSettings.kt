package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

val SERVER_SIDE_CORRECTION = BooleanSetting(
    "quiz.server-side-correction.enabled",
    "Correct quizzes on the server",
    "Students receive quiz questions without the solutions, and the server corrects their answers.",
    default = true,
    overridableInCourse = true,
    public = true,
)

val SHOW_SOLUTIONS = BooleanSetting(
    "quiz.correction.show-solutions",
    "Show solutions after a quiz",
    "The correction of a quiz contains the solutions. Otherwise students only learn which answers were right.",
    default = true,
    overridableInCourse = true,
    public = true,
)

val CLIENT_REPORTED_RESULTS = BooleanSetting(
    "quiz.client-reported-results.enabled",
    "Accept results judged by the browser",
    "Students' browsers may report which questions were answered correctly, which students can fake. " +
        "Only has an effect where quizzes are not corrected on the server.",
    default = false,
    overridableInCourse = true,
    public = true,
    globalOffWins = true,
)

@Configuration
class QuizSettings {
    @Bean
    fun quizSettingsContribution() = SettingsContribution(SERVER_SIDE_CORRECTION, SHOW_SOLUTIONS, CLIENT_REPORTED_RESULTS)
}
