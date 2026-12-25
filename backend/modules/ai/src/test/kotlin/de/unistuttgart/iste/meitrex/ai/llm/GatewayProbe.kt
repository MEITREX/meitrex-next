package de.unistuttgart.iste.meitrex.ai.llm

import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.platform.settings.Setting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.CopyOnWriteArrayList

/** Finds out what a gateway can do, with the same client as the application. */
class GatewayProbe(properties: AiProperties) {
    private val json = JsonMapper()
    private val settings = mockk<SettingsService> { every { get(any<Setting<Any>>(), any()) } answers { firstArg<Setting<Any>>().default } }
    private val models = Models(properties, settings)
    private val consumed = CopyOnWriteArrayList<Consumption>()
    private val usage = mockk<Usage> {
        every { record(any(), any(), any(), any(), any(), any()) } answers { consumed += arg<Consumption>(3) }
        every { tokensInLastDay(any()) } returns 0
    }
    private val gateway = ModelGateway(properties, models, usage, Budget(settings, usage), json)
    private val context = CallContext("smoke")
    private val lines = mutableListOf<String>()
    val report: String get() = lines.joinToString("\n")

    private fun probe(name: String, role: ModelRole, check: () -> String): Boolean {
        if (!models.isAvailable(role)) {
            lines += "- $name: no model configured"
            return false
        }
        return try {
            lines += "- $name: ok, ${check()}"
            true
        } catch (e: Throwable) {
            val root = generateSequence(e) { it.cause }.last()
            lines += "- $name: NOT SUPPORTED, ${root.javaClass.simpleName}: ${root.message?.take(300)}"
            false
        }
    }

    /** Whether the gateway can do what the tutor cannot work without: chat, streaming and tools. */
    fun run(): Boolean {
        val pieces = CopyOnWriteArrayList<String>()
        val chat = probe("chat", ModelRole.CHAT) {
            val request = ChatRequest(listOf(Message.System("Answer briefly."), Message.User("Count from 1 to 20 in digits.")))
            gateway.chat(ModelRole.CHAT, request, context) // the first answer of a model is not shown before it is complete
            val result = gateway.chat(ModelRole.CHAT, request, context, onText = { pieces += it })
            assertThat(result.text).contains("20")
            "\"${result.text.take(60).replace('\n', ' ')}\""
        }
        val streaming = probe("streaming", ModelRole.CHAT) { assertThat(pieces).hasSizeGreaterThan(1); "${pieces.size} pieces" }
        probe("token usage in streams (needed for limits)", ModelRole.CHAT) { assertThat(consumed.last().completionTokens).isNotNull(); "reported" }

        val weather = ToolDefinition(
            "get_weather", "Current weather of a city",
            mapOf("type" to "object", "properties" to mapOf("city" to mapOf("type" to "string")), "required" to listOf("city"), "additionalProperties" to false),
        )
        val question = listOf(Message.System("Use the tool for questions about the weather."), Message.User("What is the weather in Stuttgart?"))
        var calls = emptyList<ToolCall>()
        val tools = probe("tool calls", ModelRole.CHAT) {
            calls = gateway.chat(ModelRole.CHAT, ChatRequest(question, listOf(weather)), context).toolCalls
            assertThat(calls).isNotEmpty()
            assertThat(json.readTree(calls.first().arguments).path("city").asString("")).containsIgnoringCase("stuttgart")
            calls.first().arguments
        }
        val results = tools && probe("answer after a tool result, further calls forbidden", ModelRole.CHAT) {
            val messages = question + Message.Assistant("", calls) + calls.map { Message.Tool(it.id, "17 degrees, rain") }
            val result = gateway.chat(ModelRole.CHAT, ChatRequest(messages, listOf(weather), mayCallTools = false), context)
            assertThat(result.toolCalls).isEmpty()
            assertThat(result.text).contains("17")
            "\"${result.text.take(60)}\""
        }
        val schema = AnswerSchema("city", """{"type":"object","additionalProperties":false,"required":["city","population"],"properties":{"city":{"type":"string"},"population":{"type":"integer"}}}""")
        probe("structured output (with fallback to the prompt)", ModelRole.CHAT) {
            gateway.structured(ModelRole.CHAT, ChatRequest(listOf(Message.User("Name the capital of France with its population."))), schema, context).toString()
        }
        probe("embeddings", ModelRole.EMBEDDING) {
            val vectors = gateway.embed(models.nameOf(ModelRole.EMBEDDING)!!, listOf("one", "two"), ModelGateway.EmbeddingPurpose.DOCUMENT, context)
            assertThat(vectors[0].size).isLessThanOrEqualTo(4000)
            "${vectors[0].size} dimensions"
        }
        probe("vision", ModelRole.VISION) {
            val picture = java.awt.image.BufferedImage(400, 100, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
                createGraphics().apply { fillRect(0, 0, 400, 100); color = java.awt.Color.BLACK; font = font.deriveFont(48f); drawString("HASHING", 60, 65) }
            }
            val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(picture, "png", it) }.toByteArray()
            val text = gateway.chat(ModelRole.VISION, ChatRequest(listOf(Message.User("Which word is in the picture?", listOf(Image("image/png", bytes))))), context).text
            assertThat(text).containsIgnoringCase("hashing")
            "read the word"
        }
        probe("rerank", ModelRole.RERANK) {
            val scores = gateway.rerank("capital of France", listOf("Bananas are yellow.", "Paris is the capital of France."), context)
            assertThat(scores[1]).isGreaterThan(scores[0])
            "$scores"
        }
        gateway.destroy()
        return chat && streaming && tools && results
    }
}
