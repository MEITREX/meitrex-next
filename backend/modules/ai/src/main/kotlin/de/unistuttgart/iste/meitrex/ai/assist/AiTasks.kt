package de.unistuttgart.iste.meitrex.ai.assist

import de.unistuttgart.iste.meitrex.ai.AiFeatures
import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.llm.Activity
import de.unistuttgart.iste.meitrex.ai.llm.AnswerSchema
import de.unistuttgart.iste.meitrex.ai.llm.CallContext
import de.unistuttgart.iste.meitrex.ai.llm.ChatRequest
import de.unistuttgart.iste.meitrex.ai.llm.Limits
import de.unistuttgart.iste.meitrex.ai.llm.LlmException
import de.unistuttgart.iste.meitrex.ai.llm.Message
import de.unistuttgart.iste.meitrex.ai.llm.ModelGateway
import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import de.unistuttgart.iste.meitrex.ai.llm.Models
import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.contracts.ai.AiTask
import org.springframework.stereotype.Service

@Service
class AiTasks(private val gateway: ModelGateway, private val models: Models, private val features: AiFeatures, private val limits: Limits, private val properties: AiProperties) :
    AiApi {
    override val enabled get() = models.isAvailable(ModelRole.UTILITY)

    override fun complete(task: AiTask): String? {
        val role = properties.tasks[task.name] ?: ModelRole.UTILITY
        if (!models.isAvailable(role) || !features.isOn(AiSettings.ENABLED, task.courseId)) return null
        val request = ChatRequest(listOf(Message.System(task.systemPrompt), Message.User(task.userPrompt)), temperature = 0.0.takeIf { task.jsonSchema != null })
        val context = CallContext(task.name, task.userId, task.courseId)
        val activity = task.userId?.let { limits.tryAdmit(it, Activity.TASK, task.courseId) ?: return null }
        return try {
            val schema = task.jsonSchema
            if (schema == null) gateway.chat(role, request, context).text.ifBlank { null } else gateway.structured(role, request, AnswerSchema(task.name, schema), context).toString()
        } catch (_: LlmException) {
            null // logged by the gateway
        } finally {
            activity?.let(limits::settle)
        }
    }
}
