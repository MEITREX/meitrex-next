package de.unistuttgart.iste.meitrex.ai

import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import de.unistuttgart.iste.meitrex.ai.llm.Models
import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.ComputedPublicSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.TextSetting
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Component
import java.util.UUID

object AiSettings {
    private fun feature(key: String, label: String, description: String, public: Boolean = true) =
        BooleanSetting(key, label, description, default = true, overridableInCourse = true, public = public, globalOffWins = true)

    val ENABLED = feature("ai.enabled", "AI features", "Everything that sends text, pictures or sound to a model, search by meaning included. A course can switch it off, but not on if it is off here.")
    val TUTOR = feature("ai.tutor.enabled", "AI tutor", "The chat that answers questions from the course material.")
    val HINTS = feature("ai.hints.enabled", "AI hints", "Hints for quiz questions for which the lecturer wrote none.")
    val PROACTIVE_FEEDBACK = feature("ai.proactive-feedback.enabled", "Feedback after quizzes and assignments", "A short message of the tutor about the result.")
    val CODE_FEEDBACK = feature("ai.code-feedback.enabled", "Tutor reads own code", "The tutor may read the latest code submission of the student who asks.")
    val PERSONALISATION = feature("ai.personalisation.enabled", "Personalised answers", "The tutor adapts to player type and skill level.", public = false)
    val ENRICHMENT = feature("ai.enrichment.enabled", "Titles, summaries and tags", "Generated for uploaded files.", public = false)
    val TRANSCRIPTION = feature("ai.transcription.enabled", "Transcripts", "Speech of uploaded recordings becomes searchable text and captions.", public = false)

    val VERIFY = BooleanSetting("ai.tutor.verify", "Check citations", "A second model checks whether each cited page supports the statement.", default = true)
    val INSTRUCTIONS = TextSetting("ai.tutor.instructions", "Instructions for the tutor", "Added to the prompt in every course. Students can get the tutor to repeat it, so write nothing secret here.", maxLength = 4000)
    val COURSE_INSTRUCTIONS = TextSetting(
        "ai.tutor.course-instructions", "Instructions for the tutor in this course",
        "Added to the prompt in chats of this course, for example on terms or how far it may help. Students can get the tutor to repeat it, so write no solutions here.",
        maxLength = 4000, overridableInCourse = true,
    )
    val RETENTION_DAYS = IntSetting("ai.tutor.retention-days", "Days until chats are deleted", "Counted from the last question; 0 keeps them. Holds for the tutor's feedback after quizzes, too.", default = 180, range = 0..3650)
    val USAGE_RETENTION_DAYS = IntSetting(
        "ai.usage-retention-days", "Days until the use of AI is deleted",
        "Tokens for each task, model and course, without persons: who it was is forgotten after one day. For whoever wants to know what a semester costs.",
        default = 90, range = 2..3650,
    )

    private const val MOST_TOKENS = 2_000_000_000

    /** The ranges begin where a limit is of some use, so that a typing error cannot lock everybody out. */
    private fun limit(key: String, label: String, description: String, default: Int, range: IntRange = 1..100_000, courseValueBySuperUserOnly: Boolean = false) =
        IntSetting("ai.limits.$key", label, description, default, range, zeroMeansNoLimit = true, courseValueBySuperUserOnly = courseValueBySuperUserOnly)

    /**
     * Enough for 500 students who each ask one question within three minutes, if an answer takes 15 seconds. They mostly wait for the
     * model, so more cost little here. No limit would mean as many requests to the model as there are people, so 0 is not possible.
     */
    val CONCURRENT_ANSWERS = IntSetting(
        "ai.limits.concurrent-answers", "Answers at the same time",
        "How many questions the tutor answers at once. When all places are taken, further questions wait a few seconds; then people are asked to try again. " +
            "Ask the provider of the model how many it can handle. Counts for each instance of the application, if there are several.",
        default = 50, range = 1..2000,
    )
    val TURNS_PER_DAY = limit("turns-per-day", "Questions to the tutor per person", "In 24 hours. After that the tutor asks the person to come back in a few hours.", 100)
    val HINTS_PER_DAY = limit("hints-per-day", "Hints per person", "In 24 hours, for quiz questions without hints of the lecturer. After that the person gets no more for some hours.", 50)
    val TOKENS_PER_DAY = limit(
        "tokens-per-day", "Tokens per person",
        "In 24 hours, for questions and answers of all AI features. A question to the tutor takes about 20,000. After that the person cannot use the AI for some hours.",
        500_000, 20_000..MOST_TOKENS,
    )

    /** Room for 500 students who ask ten questions each on one day, if a question takes about 20,000 tokens. */
    val COURSE_TOKENS_PER_DAY = limit(
        "course-tokens-per-day", "Tokens per course", "For everybody in one course together in 24 hours. After that nobody can use the AI in this course for some hours.",
        100_000_000, 100_000..MOST_TOKENS, courseValueBySuperUserOnly = true,
    )

    /** Four such courses. */
    val TOTAL_TOKENS_PER_DAY = limit(
        "total-tokens-per-day", "Tokens of the whole installation",
        "For everybody and everything in 24 hours. After that nobody can use the AI for some hours, and new files wait to be processed.",
        400_000_000, 100_000..MOST_TOKENS,
    )
    val RETRIES_PER_DAY = limit(
        "retries-per-day", "Processing a file again",
        "How often lecturers may have one file processed again in 24 hours. It can take hours and many tokens. After that they are asked to try again the next day.", 5,
    )

    val MODELS = ModelRole.entries.associateWith {
        TextSetting("ai.model.${it.key}", "Model: ${it.key}", "${it.purpose} Empty: the model the deployment names.", maxLength = 200)
    }
}

@Configuration(proxyBeanMethods = false)
class AiSettingsConfiguration {
    @Bean
    fun aiSettings() = with(AiSettings) {
        SettingsContribution(
            ENABLED, TUTOR, HINTS, PROACTIVE_FEEDBACK, CODE_FEEDBACK, PERSONALISATION, ENRICHMENT, TRANSCRIPTION, VERIFY,
            INSTRUCTIONS, COURSE_INSTRUCTIONS, RETENTION_DAYS, USAGE_RETENTION_DAYS, CONCURRENT_ANSWERS, TURNS_PER_DAY, HINTS_PER_DAY, TOKENS_PER_DAY,
            COURSE_TOKENS_PER_DAY, TOTAL_TOKENS_PER_DAY, RETRIES_PER_DAY,
            *MODELS.values.toTypedArray(),
        )
    }

    @Bean
    fun tutorAvailable(features: AiFeatures) = available("ai.tutor.available", features::tutor)

    @Bean
    fun hintsAvailable(features: AiFeatures) = available("ai.hints.available", features::hints)

    @Bean
    fun proactiveFeedbackAvailable(features: AiFeatures) = available("ai.proactive-feedback.available", features::proactiveFeedback)

    private fun available(settingKey: String, feature: (UUID?) -> Boolean) = object : ComputedPublicSetting {
        override val key = settingKey
        override fun value(courseId: UUID?) = feature(courseId)
    }
}

/** What is on for a course: deployment, administrators, course and a configured model must all agree. */
@Component
class AiFeatures(private val settings: SettingsService, private val models: Models) {
    fun tutor(courseId: UUID?) = isOn(AiSettings.TUTOR, courseId) && models.isAvailable(ModelRole.CHAT)
    fun hints(courseId: UUID?) = isOn(AiSettings.HINTS, courseId) && models.isAvailable(ModelRole.UTILITY)
    fun proactiveFeedback(courseId: UUID?) = isOn(AiSettings.PROACTIVE_FEEDBACK, courseId) && models.isAvailable(ModelRole.UTILITY)
    fun codeFeedback(courseId: UUID?) = isOn(AiSettings.CODE_FEEDBACK, courseId)
    /** Whether the tutor has any use for the code students submit in the course. */
    fun mayReadCode(courseId: UUID) = tutor(courseId) && codeFeedback(courseId)
    fun personalisation(courseId: UUID?) = isOn(AiSettings.PERSONALISATION, courseId)

    /** For a file that belongs to several courses, one course that wants the feature is enough. A file without a course waits until it has one. */
    fun anyModel(courseIds: List<UUID>) = isOnInAny(AiSettings.ENABLED, courseIds)
    fun enrichment(courseIds: List<UUID>) = isOnInAny(AiSettings.ENRICHMENT, courseIds)
    fun transcription(courseIds: List<UUID>) = isOnInAny(AiSettings.TRANSCRIPTION, courseIds)

    fun isOn(feature: BooleanSetting, courseId: UUID?): Boolean =
        settings.get(AiSettings.ENABLED, courseId) && settings.get(feature, courseId)

    private fun isOnInAny(feature: BooleanSetting, courseIds: List<UUID>) =
        courseIds.any { isOn(feature, it) }
}
