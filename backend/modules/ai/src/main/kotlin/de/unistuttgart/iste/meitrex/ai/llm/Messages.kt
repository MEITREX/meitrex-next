package de.unistuttgart.iste.meitrex.ai.llm

import java.time.Duration
import java.util.UUID

sealed interface Message {
    data class System(val text: String) : Message
    class User(val text: String, val images: List<Image> = emptyList()) : Message
    class Assistant(val text: String, val toolCalls: List<ToolCall> = emptyList()) : Message
    class Tool(val callId: String, val text: String) : Message
}

class Image(val contentType: String, val bytes: ByteArray)

data class ToolCall(val id: String, val name: String, val arguments: String)

/** [parameters] is a JSON schema. */
class ToolDefinition(val name: String, val description: String, val parameters: Map<String, Any>)

class ChatRequest(
    val messages: List<Message>,
    val tools: List<ToolDefinition> = emptyList(),
    /** False keeps the tools in the request, which some gateways insist on, but forbids their use. */
    val mayCallTools: Boolean = true,
    val temperature: Double? = null,
    val maxTokens: Long? = null,
) {
    /** About how much the model has to read. A picture counts like a page of text. */
    val characters: Int
        get() = tools.sumOf { it.description.length + it.parameters.toString().length } + messages.sumOf { message ->
            when (message) {
                is Message.System -> message.text.length
                is Message.User -> message.text.length + message.images.size * 4000
                is Message.Assistant -> message.text.length + message.toolCalls.sumOf { it.name.length + it.arguments.length }
                is Message.Tool -> message.text.length
            }
        }
}

/** [isTruncated]: the model reached its longest answer. */
class ChatResult(val text: String, val toolCalls: List<ToolCall>, val isTruncated: Boolean)

/** What a call is for: written to the usage table. */
data class CallContext(val task: String, val userId: UUID? = null, val courseId: UUID? = null)

class Transcript(val language: String?, val text: String, val parts: List<Part>) {
    data class Part(val start: Double, val end: Double, val text: String)
}

class LlmException(val kind: Kind, message: String, val retryAfter: Duration? = null, cause: Throwable? = null) : RuntimeException(message, cause) {
    enum class Kind(val retryable: Boolean) {
        /** No model is configured for the role. */
        NOT_CONFIGURED(false),
        /** Wrong key, unknown model: an operator has to do something. */
        MISCONFIGURED(true),
        /** The [Budget] is used up. */
        BUDGET(true),
        UNAVAILABLE(true),
        RATE_LIMITED(true),
        TIMEOUT(true),
        CONTEXT_TOO_LONG(false),
        REJECTED(false),
        REFUSED(false),
        INVALID_ANSWER(false),
        CANCELLED(false),
    }
}

/** Lets another thread end a call. */
class CancelSignal {
    private var action: (() -> Unit)? = null

    @Volatile
    var isCancelled = false
        private set

    fun cancel() {
        val current = synchronized(this) {
            isCancelled = true
            action
        }
        current?.invoke()
    }

    internal fun <T> during(onCancel: () -> Unit, block: () -> T): T {
        synchronized(this) { action = onCancel }
        try {
            throwIfCancelled()
            return block()
        } finally {
            synchronized(this) { action = null }
        }
    }

    fun throwIfCancelled() {
        if (isCancelled) throw LlmException(LlmException.Kind.CANCELLED, "Cancelled")
    }
}
