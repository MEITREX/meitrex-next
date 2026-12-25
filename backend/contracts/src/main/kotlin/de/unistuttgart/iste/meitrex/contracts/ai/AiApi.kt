package de.unistuttgart.iste.meitrex.contracts.ai

import java.util.UUID

/** Implemented by the ai module. Every function has a defined result when AI is switched off. */
interface AiApi {
    val enabled: Boolean

    /** One short completion for a fixed task, such as rating a UML solution; null if AI is off or the call fails. */
    fun complete(task: AiTask): String?
}

data class AiTask(
    /** Names the task in logs, limits and settings, for example "uml-feedback". */
    val name: String,
    val systemPrompt: String,
    val userPrompt: String,
    /** Set to receive JSON that matches this JSON schema. */
    val jsonSchema: String? = null,
    val userId: UUID? = null,
    val courseId: UUID? = null,
)
