package de.unistuttgart.iste.meitrex.ai.llm

import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.stereotype.Component

enum class ModelRole(val purpose: String) {
    CHAT("Answers students."),
    UTILITY("Titles, summaries, tags, hints and feedback; the chat model if empty."),
    VERIFIER("Checks the citations of the tutor."),
    EMBEDDING("Search by meaning. After a change the index is built again in the background."),
    VISION("Reads pages and video frames without text."),
    TRANSCRIPTION("Turns speech into text."),
    RERANK("Sorts search results."),
    ;

    val key = name.lowercase()
}

/** Which model does what: the setting of the administrators, else the deployment. */
@Component
class Models(private val properties: AiProperties, private val settings: SettingsService) {
    /** Null if AI is switched off or no model is configured. */
    fun nameOf(role: ModelRole): String? {
        if (!properties.enabled || !settings.get(AiSettings.ENABLED)) return null
        return configured(role) ?: if (role == ModelRole.UTILITY) configured(ModelRole.CHAT) else null
    }

    fun isAvailable(role: ModelRole) = nameOf(role) != null

    private fun configured(role: ModelRole): String? = settings.get(AiSettings.MODELS.getValue(role)).trim().ifBlank {
        with(properties.models) {
            when (role) {
                ModelRole.CHAT -> chat
                ModelRole.UTILITY -> utility
                ModelRole.VERIFIER -> verifier
                ModelRole.EMBEDDING -> embedding
                ModelRole.VISION -> vision
                ModelRole.TRANSCRIPTION -> transcription
                ModelRole.RERANK -> rerank
            }
        }
    }.ifBlank { null }
}
