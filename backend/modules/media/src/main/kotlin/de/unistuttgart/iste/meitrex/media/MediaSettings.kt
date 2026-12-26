package de.unistuttgart.iste.meitrex.media

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.TextSetting
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

object MediaSettings {
    val MATERIAL_MAX_SIZE = IntSetting(
        "media.material.max-size-mb", "Largest file for course material (MB)",
        "Larger files are refused. An S3 store accepts at most 5 GB in one upload.",
        default = 2048, range = 1..5120, public = true,
    )
    val MATERIAL_FILE_TYPES = TextSetting(
        "media.material.file-types", "File types for course material",
        "File name extensions, separated by commas, such as \"pdf, pptx, mp4\". Empty allows every type. For documents and pictures " +
            "the beginning of the file is checked too. This is no protection against harmful files.",
        public = true,
    )
    val SUBMISSION_MAX_SIZE = IntSetting(
        "media.submission.max-size-mb", "Largest file students may hand in (MB)",
        "Larger files are refused.",
        default = 25, range = 1..5120, overridableInCourse = true, public = true,
    )
    val SUBMISSION_TOTAL_SIZE = IntSetting(
        "media.submission.max-total-size-mb", "Most a student may hand in for one exercise (MB)",
        "All files of one student together. A single file of the largest allowed size is always possible.",
        default = 200, range = 1..20480, overridableInCourse = true, public = true,
    )
    val SUBMISSION_MAX_FILES = IntSetting(
        "media.submission.max-files", "Files in one hand-in", "Whoever wants to add more is asked to delete one first.",
        default = 20, range = 1..500, overridableInCourse = true,
    )
    val SUBMISSION_MAX_HAND_INS = IntSetting(
        "media.submission.max-hand-ins", "Hand-ins of a student for one exercise",
        "Whoever wants to start another one is asked to use the last one.", default = 10, range = 1..500, overridableInCourse = true,
    )
    val SUBMISSION_UPLOADS = IntSetting(
        "media.submission.uploads-per-quarter-hour", "Uploads of a student in 15 minutes",
        "Counts files that were deleted again, too. Further uploads are refused until the 15 minutes are over. This stops scripts that would fill the storage.",
        default = 60, range = 5..100_000, zeroMeansNoLimit = true,
    )
    val SUBMISSION_FILE_TYPES = TextSetting(
        "media.submission.file-types", "File types students may hand in",
        "File name extensions, separated by commas. Empty allows every type. For documents and pictures the beginning of the file is " +
            "checked too. This is no protection against harmful files.",
        default = "pdf", overridableInCourse = true, public = true,
    )
    val FORUM_ENABLED = BooleanSetting(
        "media.forum.enabled", "Course forum", "Whether courses have a forum. Existing posts are kept while it is off.",
        default = true, overridableInCourse = true, public = true, globalOffWins = true,
    )
    val ANONYMOUS_POSTS = BooleanSetting(
        "media.forum.anonymous-posts", "Anonymous forum posts",
        "Lets authors hide their name from everybody in the course, lecturers included. The database still stores the author. " +
            "Anonymous posts earn no experience points, since those would give the author away.",
        default = false, overridableInCourse = true, public = true, globalOffWins = true,
    )
    val PROFANITY_FILTER = BooleanSetting(
        "media.forum.profanity-filter", "Filter swear words", "Replaces German and English swear words in new posts with asterisks.",
        default = true, overridableInCourse = true,
    )
    val MAX_MENTIONS = IntSetting(
        "media.forum.max-mentions", "Mentions in one post",
        "How many people a forum post may mention with @. Each of them is notified. With 0 nobody can be mentioned.",
        default = 10, range = 0..100, overridableInCourse = true,
    )
}

@Configuration
class MediaSettingsConfiguration {
    @Bean
    fun mediaSettings() = with(MediaSettings) {
        SettingsContribution(
            MATERIAL_MAX_SIZE, MATERIAL_FILE_TYPES, SUBMISSION_MAX_SIZE, SUBMISSION_TOTAL_SIZE, SUBMISSION_MAX_FILES,
            SUBMISSION_MAX_HAND_INS, SUBMISSION_UPLOADS, SUBMISSION_FILE_TYPES, FORUM_ENABLED, ANONYMOUS_POSTS, PROFANITY_FILTER, MAX_MENTIONS,
        )
    }
}
