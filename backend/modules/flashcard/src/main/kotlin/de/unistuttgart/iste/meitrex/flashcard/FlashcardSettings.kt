package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

val MAXIMUM_INTERVAL = IntSetting(
    "flashcard.maximum-interval-days",
    "Longest pause between two reviews (days)",
    "The time until a flashcard is due again doubles with every success, up to this number of days.",
    default = 36_500,
    range = 1..36_500,
    overridableInCourse = true,
)

val ROUNDS_PER_DAY = IntSetting(
    "flashcard.rounds-per-day",
    "Rounds of one flashcard set per person and day",
    "Nobody learns a set more often on a day. Students can go on after that, but further rounds count no longer for progress and experience points. " +
        "This stops scripts that would fill the database.",
    default = 100,
    range = 5..100_000,
    zeroMeansNoLimit = true,
)

@Configuration
class FlashcardSettings {
    @Bean
    fun flashcardSettingsContribution() = SettingsContribution(MAXIMUM_INTERVAL, ROUNDS_PER_DAY)
}
