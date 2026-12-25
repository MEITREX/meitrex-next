package de.unistuttgart.iste.meitrex.course

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

val SELF_ENROLLMENT = BooleanSetting(
    "course.self-enrollment.enabled",
    "Students can join courses themselves",
    "If switched off, only course administrators add members.",
    default = true,
    overridableInCourse = true,
    public = true,
)

val ANNOUNCE_CHAPTER_START = BooleanSetting(
    "course.chapters.announce-start",
    "Announce opened chapters",
    "Notify the members of a course when a chapter reaches its start date.",
    default = true,
    overridableInCourse = true,
)

val KEEP_FORMER_MEMBERS_DAYS = IntSetting(
    "course.former-members.keep-days",
    "Keep the data of people who left (days)",
    "What somebody did in a course is deleted this many days after they left it or were removed: progress, answers, " +
        "submissions and also their grades, so save the grades you still need before that. Whoever joins again earlier " +
        "finds everything as it was. With 0 it is deleted in the next night.",
    default = 90,
    range = 0..3650,
    overridableInCourse = true,
    public = true,
)

@Configuration
class CourseSettings {
    @Bean
    fun courseSettingsContribution() =
        SettingsContribution(SELF_ENROLLMENT, ANNOUNCE_CHAPTER_START, KEEP_FORMER_MEMBERS_DAYS)
}
