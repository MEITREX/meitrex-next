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
    val RETENTION_DAYS = IntSetting("ai.tutor.retention-days", "Days until chats are deleted", "Counted from the last question; 0 keeps them.", default = 180)
    val TURNS_PER_DAY = IntSetting("ai.limits.turns-per-day", "Questions to the tutor", "Per user in 24 hours.", default = 100)
    val HINTS_PER_DAY = IntSetting("ai.limits.hints-per-day", "Hints", "Per user in 24 hours.", default = 50)
    val TOKENS_PER_DAY = IntSetting("ai.limits.tokens-per-day", "Tokens", "Per user in 24 hours, questions and answers of all features.", default = 500_000)

    /** Room for 500 students who ask five questions each, if a question takes about 20,000 tokens. */
    val COURSE_TOKENS_PER_DAY = IntSetting("ai.limits.course-tokens-per-day", "Tokens of a course", "For everybody in one course together in 24 hours; 0: no limit.", default = 50_000_000)
    val TOTAL_TOKENS_PER_DAY = IntSetting(
        "ai.limits.total-tokens-per-day", "Tokens of the installation",
        "For everybody and everything in 24 hours; 0: no limit. The processing of files counts too, and waits when they are used up.", default = 200_000_000,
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
            INSTRUCTIONS, COURSE_INSTRUCTIONS, RETENTION_DAYS, TURNS_PER_DAY, HINTS_PER_DAY, TOKENS_PER_DAY, COURSE_TOKENS_PER_DAY, TOTAL_TOKENS_PER_DAY,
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
