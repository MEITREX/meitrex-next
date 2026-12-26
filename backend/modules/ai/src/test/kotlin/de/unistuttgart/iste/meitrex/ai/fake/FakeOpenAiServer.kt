package de.unistuttgart.iste.meitrex.ai.fake

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

/**
 * Stands in for an OpenAI-compatible gateway. Answers to chat requests come from [script], in order; when it is empty, from
 * [respond], which by default behaves like a dutiful tutor: it searches once and then cites what it found.
 * Embeddings are the same for the same text, and similar for texts that share words.
 */
class FakeOpenAiServer(port: Int = 0) : AutoCloseable {
    sealed interface Reply {
        class Text(val text: String, val pieces: Int = 4, val delayMillis: Long = 0, val finish: String = "stop") : Reply
        class ToolCalls(vararg val calls: Pair<String, String>, val narration: String = "") : Reply
        class Error(val status: Int, val message: String = "error", val headers: Map<String, String> = emptyMap()) : Reply
        /** Begins with status 200, but then sends an error instead of an answer, as gateways do whose model server fails. */
        class ErrorInStream(val message: String = "no server") : Reply
        /** Closes the connection in the middle of the answer. */
        class Broken(val text: String) : Reply
        /** Sends the beginning and then nothing more. */
        class Hanging(val text: String) : Reply
    }

    class Request(val path: String, val body: JsonNode, val raw: String) {
        val model: String get() = body.path("model").asString("")
        val messages: List<JsonNode> get() = body.path("messages").values().toList()
        val tools: List<String> get() = body.path("tools").values().map { it.path("function").path("name").asString("") }
        val lastMessage: String get() = messages.last().path("content").let { if (it.isString) it.asString() else it.toString() }
        val schemaName: String? get() = body.path("response_format").path("json_schema").path("name").asString("").ifEmpty { null }
    }

    private val json = JsonMapper()
    private val transcriptions = AtomicInteger()
    val requests = CopyOnWriteArrayList<Request>()
    val script = ConcurrentLinkedDeque<Reply>()
    @Volatile var respond: (Request) -> Reply = ::dutiful
    /** Embedding requests fail with this status if set. */
    @Volatile var embeddingError: Int? = null
    /** What was said in the nth recording, counted from 0; null fails with status 503. */
    @Volatile var transcribe: (Int) -> String? = DEFAULT_TRANSCRIPT
    @Volatile var transcriptionError = 503
    /** Runs once, during the next embedding request. */
    @Volatile var onEmbedding: (() -> Unit)? = null
    /** Some reasoning models refuse the parameter. */
    @Volatile var acceptsTemperature = true
    @Volatile var acceptsReasoning = true
    /** Some gateways leave the token counts out of streams. */
    @Volatile var reportsUsage = true
    /** Sends only the head of an answer to rerank requests. */
    @Volatile var rerankHangs = false
    /** If false, requests with a JSON schema are refused, as some gateways do. */
    @Volatile var supportsSchemas = true
    /** Texts with this word are refused by the embedding model. */
    @Volatile var poison: String? = null

    private val server = HttpServer.create(InetSocketAddress(port), 0).apply {
        executor = Executors.newVirtualThreadPerTaskExecutor()
        createContext("/v1/chat/completions") { handle(it, ::chat) }
        createContext("/v1/embeddings") { handle(it, ::embeddings) }
        createContext("/v1/audio/transcriptions") { handle(it) { exchange, _ -> transcription(exchange) } }
        createContext("/v1/rerank") { handle(it, ::rerank) }
        createContext("/v1/models") { handle(it) { exchange, _ -> exchange.sendJson(200, mapOf("object" to "list", "data" to listOf("chat", "embed").map { id -> mapOf("id" to id, "object" to "model") })) } }
        start()
    }
    val baseUrl = "http://localhost:${server.address.port}/v1"

    fun chatRequests() = requests.filter { it.path.endsWith("/chat/completions") }

    fun reset() {
        requests.clear()
        script.clear()
        transcriptions.set(0)
        respond = ::dutiful
        embeddingError = null
        transcribe = DEFAULT_TRANSCRIPT
        supportsSchemas = true
        poison = null
        transcriptionError = 503
        onEmbedding = null
        acceptsTemperature = true
        acceptsReasoning = true
        reportsUsage = true
        rerankHangs = false
    }

    override fun close() = server.stop(0)

    private fun handle(exchange: HttpExchange, answer: (HttpExchange, Request) -> Unit) = exchange.use {
        val raw = exchange.requestBody.readBytes().decodeToString()
        val isJson = exchange.requestHeaders.getFirst("Content-Type").orEmpty().startsWith("application/json")
        val request = Request(exchange.requestURI.path, if (isJson) json.readTree(raw) else json.createObjectNode(), if (isJson) raw else "")
        requests += request
        runCatching { answer(exchange, request) } // a client that hangs up is part of some tests
        Unit
    }

    private fun chat(exchange: HttpExchange, request: Request) {
        if (!supportsSchemas && request.schemaName != null) return exchange.sendError(400, "response_format is not supported")
        if (!acceptsTemperature && request.body.has("temperature")) return exchange.sendError(400, "Unsupported parameter: temperature")
        if (!acceptsReasoning && request.body.has("reasoning_effort")) return exchange.sendError(400, "Unsupported parameter: reasoning_effort")
        val reply = script.poll() ?: respond(request)
        if (reply is Reply.Error) return exchange.sendError(reply.status, reply.message, reply.headers)
        if (!request.body.path("stream").asBoolean(false)) return exchange.sendJson(200, completion(request, reply))
        exchange.responseHeaders.add("Content-Type", "text/event-stream")
        exchange.sendResponseHeaders(200, 0)
        val out = exchange.responseBody
        fun event(delta: Map<String, Any?>, finish: String? = null) {
            out.write("data: ${json.writeValueAsString(chunk(request, listOf(mapOf("index" to 0, "delta" to delta, "finish_reason" to finish))))}\n\n".toByteArray())
            out.flush()
        }
        if (reply is Reply.ErrorInStream) return out.write("data: ${json.writeValueAsString(mapOf("error" to mapOf("message" to reply.message, "type" to "server_error")))}\n\n".toByteArray())
        event(mapOf("role" to "assistant", "content" to ""))
        when (reply) {
            is Reply.Text -> {
                reply.text.chunked((reply.text.length / reply.pieces).coerceAtLeast(1)).forEach {
                    event(mapOf("content" to it))
                    if (reply.delayMillis > 0) Thread.sleep(reply.delayMillis)
                }
                event(emptyMap(), reply.finish)
            }
            is Reply.ToolCalls -> {
                if (reply.narration.isNotEmpty()) event(mapOf("content" to reply.narration))
                reply.calls.forEachIndexed { index, (name, arguments) ->
                    event(mapOf("tool_calls" to listOf(mapOf("index" to index, "id" to "call_${requests.size}_$index", "type" to "function", "function" to mapOf("name" to name, "arguments" to "")))))
                    arguments.chunked(7).forEach { event(mapOf("tool_calls" to listOf(mapOf("index" to index, "function" to mapOf("arguments" to it))))) }
                }
                event(emptyMap(), "tool_calls")
            }
            is Reply.Broken -> return event(mapOf("content" to reply.text))
            is Reply.Hanging -> {
                event(mapOf("content" to reply.text))
                Thread.sleep(60_000)
            }
            is Reply.Error, is Reply.ErrorInStream -> error("handled above")
        }
        out.write("data: ${json.writeValueAsString(chunk(request, emptyList()) + if (reportsUsage) mapOf("usage" to usage(request)) else emptyMap())}\n\ndata: [DONE]\n\n".toByteArray())
    }

    private fun usage(request: Request) = (request.raw.length / 4).let { mapOf("prompt_tokens" to it, "completion_tokens" to 20, "total_tokens" to it + 20) }

    private fun chunk(request: Request, choices: List<Any>) =
        mapOf("id" to "chatcmpl-fake", "object" to "chat.completion.chunk", "created" to 1, "model" to request.model, "choices" to choices)

    private fun completion(request: Request, reply: Reply): Map<String, Any?> {
        val calls = (reply as? Reply.ToolCalls)?.calls?.mapIndexed { index, (name, arguments) ->
            mapOf("id" to "call_$index", "type" to "function", "function" to mapOf("name" to name, "arguments" to arguments))
        }
        val message = if (calls != null) mapOf("role" to "assistant", "content" to null, "tool_calls" to calls) else mapOf("role" to "assistant", "content" to (reply as? Reply.Text)?.text.orEmpty())
        return mapOf(
            "id" to "chatcmpl-fake", "object" to "chat.completion", "created" to 1, "model" to request.model, "usage" to usage(request),
            "choices" to listOf(mapOf("index" to 0, "message" to message, "finish_reason" to if (calls != null) "tool_calls" else "stop")),
        )
    }

    /** What a model would do that follows its instructions but knows nothing. */
    fun dutiful(request: Request): Reply {
        val schema = request.body.path("response_format").path("json_schema").path("schema")
        if (schema.isObject) return Reply.Text(json.writeValueAsString(example(schema)))
        val content = request.messages.last().path("content")
        if (content.isArray && content.values().any { it.path("type").asString("") == "image_url" }) return Reply.Text("Text read from a picture")
        val lastRole = request.messages.last().path("role").asString("")
        val number = Regex("""\[S(\d+)]""").find(request.lastMessage)?.groupValues?.get(1)
        return when {
            lastRole == "user" && "search_materials" in request.tools ->
                Reply.ToolCalls("search_materials" to json.writeValueAsString(mapOf("query" to request.lastMessage)), narration = "Let me look.")
            lastRole == "tool" && number != null -> {
                val line = request.lastMessage.substringAfter("[S$number]").lines().drop(1).firstOrNull { it.isNotBlank() }.orEmpty().take(200)
                Reply.Text("The material says: ${line.trimEnd('.')} [S$number].")
            }
            lastRole == "tool" -> Reply.Text("The course material does not answer this.")
            else -> Reply.Text("This is an answer of the stand-in for a language model.")
        }
    }

    /** The simplest value that matches a JSON schema. */
    private fun example(schema: JsonNode): Any? = when (schema.path("type").let { if (it.isArray) it.values().first().asString() else it.asString("") }) {
        "object" -> schema.path("properties").properties().associate { (name, part) -> name to example(part) }
        "array" -> listOf(example(schema.path("items")))
        "integer", "number" -> 1
        "boolean" -> true
        else -> schema.path("enum").values().firstOrNull()?.asString() ?: "Example"
    }

    private fun embeddings(exchange: HttpExchange, request: Request) {
        onEmbedding?.let { hook -> onEmbedding = null; hook() }
        embeddingError?.let { return exchange.sendError(it, "embedding failed") }
        val input = request.body.path("input").let { if (it.isArray) it.values().map { text -> text.asString() } else listOf(it.asString("")) }
        poison?.let { word -> if (input.any { word in it }) return exchange.sendError(400, "input is not acceptable") }
        val size = request.body.get("dimensions")?.asInt() ?: if ("large" in request.model) 128 else 64
        val data = input.mapIndexed { index, text -> mapOf("object" to "embedding", "index" to index, "embedding" to embed(text, size)) }
        exchange.sendJson(200, mapOf("object" to "list", "model" to request.model, "data" to data, "usage" to mapOf("prompt_tokens" to 5, "total_tokens" to 5)))
    }

    private fun embed(text: String, size: Int): List<Float> {
        val vector = FloatArray(size)
        Regex("""[\p{L}\d]{3,}""").findAll(text.lowercase()).forEach { vector[Math.floorMod(it.value.take(6).hashCode() * 31, size)] += 1f }
        val length = sqrt(vector.fold(0f) { sum, x -> sum + x * x })
        return if (length == 0f) List(size) { 0.01f } else vector.map { it / length }
    }

    private fun transcription(exchange: HttpExchange) {
        val text = transcribe(transcriptions.getAndIncrement()) ?: return exchange.sendError(transcriptionError, "transcription failed")
        val segment = mapOf(
            "id" to 0, "seek" to 0, "start" to 0.0, "end" to 4.0, "text" to " $text", "tokens" to listOf(1), "temperature" to 0.0,
            "avg_logprob" to -0.1, "compression_ratio" to 1.0, "no_speech_prob" to 0.01,
        )
        exchange.sendJson(200, mapOf("task" to "transcribe", "language" to "english", "duration" to 10.0, "text" to text, "segments" to listOf(segment)))
    }

    private fun rerank(exchange: HttpExchange, request: Request) {
        if (rerankHangs) {
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.apply { write(' '.code) }.flush()
            return Thread.sleep(20_000)
        }
        val words = request.body.path("query").asString("").lowercase().split(' ').toSet()
        val scores = request.body.path("documents").values().mapIndexed { index, text ->
            index to text.asString("").lowercase().split(Regex("\\W+")).count { it in words }.toDouble()
        }.sortedByDescending { it.second }
        exchange.sendJson(200, mapOf("results" to scores.map { (index, score) -> mapOf("index" to index, "relevance_score" to score) }))
    }

    private fun HttpExchange.sendJson(status: Int, body: Any) {
        val bytes = json.writeValueAsBytes(body)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }

    private fun HttpExchange.sendError(status: Int, message: String, headers: Map<String, String> = emptyMap()) {
        headers.forEach { (name, value) -> responseHeaders.add(name, value) }
        sendJson(status, mapOf("error" to mapOf("message" to message, "type" to "fake", "code" to "$status")))
    }

    private companion object {
        val DEFAULT_TRANSCRIPT: (Int) -> String? = { "This is what was said in recording $it." }
    }
}

/** Runs the server on the port given as argument, to try the whole application without a real model. */
fun main(args: Array<String>) {
    val server = FakeOpenAiServer(args.firstOrNull()?.toInt() ?: 4000)
    println("Stand-in for a model gateway. MEITREX_AI_BASE_URL=${server.baseUrl}, any model name works.")
    Thread.currentThread().join()
}
