package de.unistuttgart.iste.meitrex.ai.llm

import com.openai.client.OpenAIClient
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.openai.core.JsonValue
import com.openai.core.MultipartField
import com.openai.core.Timeout
import com.openai.errors.OpenAIServiceException
import com.openai.models.FunctionDefinition
import com.openai.models.FunctionParameters
import com.openai.models.ReasoningEffort
import com.openai.models.ResponseFormatJsonSchema
import com.openai.models.audio.AudioResponseFormat
import com.openai.models.audio.transcriptions.TranscriptionCreateParams
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam
import com.openai.models.chat.completions.ChatCompletionContentPart
import com.openai.models.chat.completions.ChatCompletionContentPartImage
import com.openai.models.chat.completions.ChatCompletionContentPartText
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionFunctionTool
import com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall
import com.openai.models.chat.completions.ChatCompletionStreamOptions
import com.openai.models.chat.completions.ChatCompletionToolChoiceOption
import com.openai.models.chat.completions.ChatCompletionToolMessageParam
import com.openai.models.embeddings.EmbeddingCreateParams
import de.unistuttgart.iste.meitrex.ai.AiProperties
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.InputStream
import java.net.ConnectException
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import de.unistuttgart.iste.meitrex.ai.llm.LlmException.Kind

/** The only place that talks to models: an OpenAI-compatible API, usually a gateway in front of the real providers. */
@Component
class ModelGateway(
    private val properties: AiProperties,
    private val models: Models,
    private val usage: Usage,
    private val budget: Budget,
    private val json: JsonMapper,
) : DisposableBean {
    private val log = LoggerFactory.getLogger(javaClass)
    private val lazyClient = lazy {
        OpenAIOkHttpClient.builder()
            .baseUrl(properties.baseUrl)
            .apiKey(properties.apiKey.ifBlank { "none" })
            .timeout(Timeout.builder().connect(properties.timeouts.connect).read(properties.timeouts.read).request(properties.timeouts.call).build())
            .maxRetries(1)
            .build()
    }
    private val client: OpenAIClient by lazyClient
    private val http = lazy { HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(properties.timeouts.connect).build() }
    private val lastErrors = ConcurrentHashMap<ModelRole, String>()

    /** Models that refuse a JSON schema but answer when it is in the prompt. */
    private val withoutSchemaSupport = ConcurrentHashMap.newKeySet<String>()

    /** Models that refuse the temperature but answer without it. */
    private val withoutTemperature = ConcurrentHashMap.newKeySet<String>()

    /** The same for `reasoning_effort`. */
    private val withoutReasoning = ConcurrentHashMap.newKeySet<String>()

    /**
     * How many more complete answers without reasoning a model has to give before its text is shown while it is being written.
     * One for a model not seen before, more for one that has shown its reasoning.
     */
    private val answersUntilTrusted = ConcurrentHashMap<String, Int>()

    fun lastError(role: ModelRole): String? = lastErrors[role]

    /**
     * Streams one answer. [onText] gets the pieces on another thread; [onReset] says that all pieces so far are void.
     * Reasoning that a model writes into its answer is left out, see [ThoughtFilter].
     */
    fun chat(
        role: ModelRole,
        request: ChatRequest,
        context: CallContext,
        timeout: Duration = properties.timeouts.call,
        cancel: CancelSignal = CancelSignal(),
        onReset: () -> Unit = {},
        onText: (String) -> Unit = {},
    ): ChatResult = complete(role, modelFor(role), request, null, context, timeout, cancel, onReset, onText)

    private fun complete(
        role: ModelRole, model: String, request: ChatRequest, schema: AnswerSchema?, context: CallContext, timeout: Duration,
        cancel: CancelSignal = CancelSignal(), onReset: () -> Unit = {}, onText: (String) -> Unit = {},
    ): ChatResult {
        val end = System.nanoTime() + timeout.toNanos()
        fun remaining() = Duration.ofNanos((end - System.nanoTime()).coerceAtLeast(1))
        fun call(temperature: Double?, reasoning: String?): ChatResult {
            val params = params(model, request, temperature).apply {
                reasoning?.let { reasoningEffort(ReasoningEffort.of(it)) }
                schema?.let { responseFormat(it.toResponseFormat(json)) }
            }.build()
            val pauses = PAUSES_BEFORE_RETRY.iterator()
            while (true) {
                var received = false
                try {
                    return metered(role, model, context, request.characters) { consumption ->
                        try {
                            interruptible(remaining(), cancel) { isActive ->
                                stream(params, model, consumption, { if (isActive()) onReset() }) { if (isActive()) onText(it) }
                            }
                        } finally {
                            received = consumption.receivedCharacters > 0
                        }
                    }
                } catch (e: LlmException) {
                    // the SDK repeats a request that is answered with an error, but not one whose stream begins with it
                    val isInStream = (e.cause as? OpenAIServiceException)?.statusCode() == 200
                    if (e.kind != Kind.UNAVAILABLE || !isInStream || received || !pauses.hasNext()) throw e
                    val pause = pauses.next()
                    if (pause >= remaining()) throw e
                    cancel.during({}) { Thread.sleep(pause) }
                }
            }
        }
        val temperature = request.temperature?.takeUnless { model in withoutTemperature }
        val reasoning = properties.reasoning[role]?.takeUnless { it.isBlank() || model in withoutReasoning }
        // a model that refuses the request may only dislike one of these two
        val attempts = listOf(temperature to reasoning, temperature to null, null to reasoning, null to null).distinct()
        lateinit var refused: LlmException
        for ((usedTemperature, usedReasoning) in attempts) {
            try {
                return call(usedTemperature, usedReasoning).also {
                    if (usedTemperature != temperature) withoutTemperature += model
                    if (usedReasoning != reasoning) {
                        withoutReasoning += model
                        log.warn("Model {} refuses reasoning_effort; it is left out from now on", model)
                    }
                }
            } catch (e: LlmException) {
                if (e.kind != Kind.REJECTED) throw e
                refused = e
            }
        }
        throw refused
    }

    /** An answer that matches [schema]. Invalid answers are returned to the model once. */
    fun structured(
        role: ModelRole,
        request: ChatRequest,
        schema: AnswerSchema,
        context: CallContext,
        timeout: Duration = properties.timeouts.call,
    ): JsonNode {
        val model = modelFor(role)
        fun ask(messages: List<Message>, withSchema: Boolean = model !in withoutSchemaSupport): String {
            val all = if (withSchema) messages else messages + Message.User("Answer only with a JSON object that matches this JSON schema:\n${schema.json}")
            val changed = ChatRequest(all, temperature = request.temperature, maxTokens = request.maxTokens)
            return complete(role, model, changed, schema.takeIf { withSchema }, context, timeout).text
        }

        val first = try {
            ask(request.messages)
        } catch (e: LlmException) {
            if (e.kind != Kind.REJECTED || model in withoutSchemaSupport) throw e
            // the schema is only to blame if the same request is accepted without it
            ask(request.messages, withSchema = false).also {
                withoutSchemaSupport += model
                log.warn("Model {} refuses JSON schemas; it gets them in the prompt from now on", model)
            }
        }
        val problem = try {
            return schema.parse(first, json)
        } catch (e: IllegalArgumentException) {
            e.message
        }
        val second = ask(request.messages + Message.Assistant(first) + Message.User("This is not what I need: $problem Answer again, only with the corrected JSON object."))
        return try {
            schema.parse(second, json)
        } catch (e: IllegalArgumentException) {
            throw LlmException(Kind.INVALID_ANSWER, "No valid JSON for ${schema.name}: ${e.message}")
        }
    }

    enum class EmbeddingPurpose { DOCUMENT, QUERY }

    /** Uses [model] rather than the configured one, because an index has to be asked with the model that built it. */
    fun embed(
        model: String,
        texts: List<String>,
        purpose: EmbeddingPurpose,
        context: CallContext,
        timeout: Duration = properties.timeouts.call,
    ): List<FloatArray> {
        val prefix = if (purpose == EmbeddingPurpose.QUERY) properties.embeddingQueryPrefix else properties.embeddingDocumentPrefix
        val params = EmbeddingCreateParams.builder().model(model)
            .inputOfArrayOfStrings(texts.map { prefix + it })
            .encodingFormat(EmbeddingCreateParams.EncodingFormat.FLOAT)
        properties.embeddingDimensions?.let { params.dimensions(it.toLong()) }
        return metered(ModelRole.EMBEDDING, model, context, texts.sumOf { it.length }) { consumption ->
            interruptible(timeout, CancelSignal()) {
                val response = client.embeddings().create(params.build())
                val vectors = response.data().orElse(emptyList()).withIndex()
                    .sortedBy { (position, item) -> item.index().orElse(position.toLong()) }
                    .map { (_, item) -> item.embeddingOrThrow().toFloatArray() }
                if (vectors.size != texts.size) throw LlmException(Kind.UNAVAILABLE, "Got ${vectors.size} vectors for ${texts.size} texts")
                consumption.promptTokens = response.usage().orElse(null)?.promptTokens()?.orElse(null)?.toInt()
                vectors
            }
        }
    }

    fun transcribe(audio: ByteArray, contentType: String, context: CallContext): Transcript {
        val model = modelFor(ModelRole.TRANSCRIPTION)
        val params = TranscriptionCreateParams.builder().model(model).file(
            MultipartField.builder<InputStream>().value(audio.inputStream()).filename("audio." + contentType.substringAfter('/')).contentType(contentType).build(),
        )
        if (properties.transcriptionTimestamps) {
            params.responseFormat(AudioResponseFormat.VERBOSE_JSON).addTimestampGranularity(TranscriptionCreateParams.TimestampGranularity.SEGMENT)
        } else {
            params.responseFormat(AudioResponseFormat.JSON)
        }
        return metered(ModelRole.TRANSCRIPTION, model, context, characters = null) {
            interruptible(properties.timeouts.call, CancelSignal()) {
                val response = client.audio().transcriptions().create(params.build())
                if (response.isVerbose()) {
                    val verbose = response.asVerbose()
                    Transcript(
                        verbose.language().orElse(null),
                        verbose.text().orElse(""),
                        verbose.segments().orElse(emptyList()).map {
                            Transcript.Part(it.start().orElse(0.0), it.end().orElse(0.0), it.text().orElse("").trim())
                        },
                    )
                } else {
                    Transcript(null, response.asTranscription().text().orElse(""), emptyList())
                }
            }
        }
    }

    /** A score per passage, higher is better. This endpoint is a convention of gateways and not part of the OpenAI API. */
    fun rerank(query: String, passages: List<String>, context: CallContext): List<Double> {
        val model = modelFor(ModelRole.RERANK)
        val body = json.writeValueAsString(mapOf("model" to model, "query" to query, "documents" to passages, "top_n" to passages.size))
        val request = HttpRequest.newBuilder(URI(properties.baseUrl.trimEnd('/') + "/rerank")).timeout(properties.timeouts.search)
            .header("Content-Type", "application/json").header("Authorization", "Bearer ${properties.apiKey}")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build()
        return metered(ModelRole.RERANK, model, context, passages.sumOf { it.length + query.length }) { consumption ->
            // the time limit of the request ends with the head of the answer
            val response = interruptible(properties.timeouts.search, CancelSignal()) { http.value.send(request, HttpResponse.BodyHandlers.ofString()) }
            if (response.statusCode() != 200) {
                consumption.isFree = true
                throw LlmException(kindOf(response.statusCode(), response.body()), "Rerank answered ${response.statusCode()}")
            }
            val scores = DoubleArray(passages.size) { Double.NEGATIVE_INFINITY }
            json.readTree(response.body()).path("results").forEach { result ->
                val index = result.path("index").asInt(-1)
                if (index in scores.indices) scores[index] = result.path("relevance_score").asDouble(0.0)
            }
            scores.toList()
        }
    }

    private fun modelFor(role: ModelRole) = models.nameOf(role) ?: throw LlmException(Kind.NOT_CONFIGURED, "No model for ${role.key}")

    private fun params(model: String, request: ChatRequest, temperature: Double?): ChatCompletionCreateParams.Builder {
        val builder = ChatCompletionCreateParams.builder().model(model)
            .streamOptions(ChatCompletionStreamOptions.builder().includeUsage(true).build())
        temperature?.let { builder.temperature(it) }
        request.maxTokens?.let { builder.maxCompletionTokens(it) }
        request.messages.forEach { message ->
            when (message) {
                is Message.System -> builder.addSystemMessage(message.text)
                is Message.User -> if (message.images.isEmpty()) builder.addUserMessage(message.text) else builder.addUserMessageOfArrayOfContentParts(message.parts())
                is Message.Assistant -> builder.addMessage(message.toParam())
                is Message.Tool -> builder.addMessage(ChatCompletionToolMessageParam.builder().toolCallId(message.callId).content(message.text).build())
            }
        }
        request.tools.forEach { tool ->
            val parameters = FunctionParameters.builder().putAllAdditionalProperties(tool.parameters.mapValues { JsonValue.from(it.value) }).build()
            val function = FunctionDefinition.builder().name(tool.name).description(tool.description).parameters(parameters).build()
            builder.addTool(ChatCompletionFunctionTool.builder().function(function).build())
        }
        if (request.tools.isNotEmpty() && !request.mayCallTools) builder.toolChoice(ChatCompletionToolChoiceOption.Auto.NONE)
        return builder
    }

    private fun Message.User.parts(): List<ChatCompletionContentPart> =
        listOf(ChatCompletionContentPart.ofText(ChatCompletionContentPartText.builder().text(text).build())) + images.map {
            val url = "data:${it.contentType};base64,${Base64.getEncoder().encodeToString(it.bytes)}"
            ChatCompletionContentPart.ofImageUrl(
                ChatCompletionContentPartImage.builder().imageUrl(ChatCompletionContentPartImage.ImageUrl.builder().url(url).build()).build(),
            )
        }

    private fun Message.Assistant.toParam(): ChatCompletionAssistantMessageParam {
        val builder = ChatCompletionAssistantMessageParam.builder().content(text)
        toolCalls.forEach {
            val function = ChatCompletionMessageFunctionToolCall.Function.builder().name(it.name).arguments(it.arguments).build()
            builder.addToolCall(ChatCompletionMessageFunctionToolCall.builder().id(it.id).function(function).build())
        }
        return builder.build()
    }

    private fun stream(params: ChatCompletionCreateParams, model: String, consumption: Consumption, onReset: () -> Unit, onText: (String) -> Unit): ChatResult {
        class PartialCall(var id: String = "", var name: String = "", val arguments: StringBuilder = StringBuilder())

        val thoughts = ThoughtFilter(isTrusted = answersUntilTrusted.getOrDefault(model, 1) == 0, onReset, onText)
        val calls = sortedMapOf<Long, PartialCall>()
        var finish: String? = null
        var refused = false
        client.chat().completions().createStreaming(params).use { response ->
            for (chunk in response.stream()) {
                chunk.usage().orElse(null)?.let {
                    consumption.promptTokens = it.promptTokens().orElse(null)?.toInt()
                    consumption.completionTokens = it.completionTokens().orElse(null)?.toInt()
                }
                val choice = chunk.choices().orElse(emptyList()).firstOrNull() ?: continue
                choice.finishReason().orElse(null)?.let { finish = it.asString() }
                val delta = choice.delta().orElse(null) ?: continue
                if (!delta.refusal().orElse(null).isNullOrEmpty()) refused = true
                delta.content().orElse(null)?.replace("\u0000", "")?.let { piece ->
                    consumption.receivedCharacters += piece.length
                    thoughts.push(piece)
                    if (thoughts.hadUnopenedThought) answersUntilTrusted[model] = TRUST_AFTER_REASONING
                }
                delta.toolCalls().orElse(emptyList()).forEach { part ->
                    val id = part.id().orElse(null).orEmpty()
                    // some gateways leave out the index: a new id then starts a new call
                    val index = part.index().orElse(null)
                        ?: calls.entries.find { it.value.id == id }?.key
                        ?: if (id.isEmpty() && calls.isNotEmpty()) calls.lastKey() else calls.size.toLong()
                    val call = calls.getOrPut(index) { PartialCall() }
                    if (id.isNotEmpty()) call.id = id
                    consumption.receivedCharacters += id.length
                    part.function().orElse(null)?.let { function ->
                        function.name().orElse(null)?.takeIf { it.isNotEmpty() }?.let { call.name = it }
                        function.arguments().orElse(null)?.let {
                            consumption.receivedCharacters += it.length
                            call.arguments.append(it)
                        }
                    }
                }
                if (consumption.receivedCharacters > MAX_ANSWER) {
                    finish = "length"
                    break
                }
            }
        }
        if (refused || finish == "content_filter") throw LlmException(Kind.REFUSED, "The model refused to answer")
        if (finish == null) throw LlmException(Kind.UNAVAILABLE, "The stream ended before the answer was complete")
        val isComplete = finish != "length"
        val text = thoughts.end(isComplete)
        if (isComplete && !thoughts.hadUnopenedThought) answersUntilTrusted.compute(model) { _, left -> ((left ?: 1) - 1).coerceAtLeast(0) }
        val toolCalls = calls.entries.filter { it.value.name.isNotEmpty() }
            .map { (index, call) -> ToolCall(call.id.ifEmpty { "call_$index" }, call.name, call.arguments.toString().ifBlank { "{}" }) }
        return ChatResult(text, toolCalls, !isComplete)
    }

    /**
     * Runs [block] in a thread of its own, so that waiting for a slow server can end at [timeout] or by [cancel]. Only HTTP
     * happens in there: an interrupt would close a database connection for good.
     */
    private fun <T> interruptible(timeout: Duration, cancel: CancelSignal, block: (isActive: () -> Boolean) -> T): T {
        val result = CompletableFuture<T>()
        val worker = Thread.ofVirtual().name("model-call").unstarted {
            try {
                result.complete(block { !result.isDone })
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
        fun abort(kind: Kind, message: String) {
            result.completeExceptionally(LlmException(kind, message))
            worker.interrupt()
        }
        return cancel.during({ abort(Kind.CANCELLED, "Cancelled") }) {
            worker.start()
            try {
                result.get(timeout.toMillis().coerceAtLeast(1), TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                abort(Kind.TIMEOUT, "No complete answer within $timeout")
                throw LlmException(Kind.TIMEOUT, "No complete answer within $timeout", cause = e)
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }
    }

    /** [characters]: how much is sent, null if tokens don't tell anything about this kind of call. */
    private fun <T> metered(role: ModelRole, model: String, context: CallContext, characters: Int?, block: (Consumption) -> T): T {
        // what users do has been admitted by Limits
        if (context.userId == null) budget.problem(context.courseId)?.let { throw LlmException(Kind.BUDGET, it) }
        val consumption = Consumption(characters)
        val start = System.nanoTime()
        fun millis() = (System.nanoTime() - start) / 1_000_000
        try {
            val result = block(consumption)
            usage.record(context, role, model, consumption, millis(), "OK")
            lastErrors.remove(role)
            return result
        } catch (e: Exception) {
            val translated = translate(e)
            if (e is OpenAIServiceException || generateSequence<Throwable>(e) { it.cause }.any { it is ConnectException || it is UnknownHostException }) consumption.isFree = true
            usage.record(context, role, model, consumption, millis(), translated.kind.name)
            if (translated.kind != Kind.CANCELLED) {
                lastErrors[role] = "${translated.kind}: ${translated.message.orEmpty().take(300)}"
                log.warn("Model {} failed for {}: {} {}", model, context.task, translated.kind, (e as? OpenAIServiceException)?.statusCode() ?: e.javaClass.simpleName)
            }
            throw translated
        }
    }

    /** The text of a provider stays out: it may repeat parts of the prompt, thus of a chat, and is shown to administrators and stored with jobs. */
    private fun translate(e: Exception): LlmException = when (e) {
        is LlmException -> e
        is OpenAIServiceException -> {
            val retryAfter = e.headers().orElse(null)?.values("Retry-After")?.firstOrNull()?.toLongOrNull()?.let(Duration::ofSeconds)
            LlmException(kindOf(e.statusCode(), e.message.orEmpty()), "HTTP ${e.statusCode()}" + e.code().orElse(null)?.takeIf(ERROR_CODE::matches)?.let { ", $it" }.orEmpty(), retryAfter, e)
        }
        is java.net.http.HttpTimeoutException -> LlmException(Kind.TIMEOUT, "Timed out", cause = e)
        else -> {
            val reason = generateSequence<Throwable>(e) { it.cause }.last()
            // a connection that fails knows only the address
            LlmException(Kind.UNAVAILABLE, reason.javaClass.simpleName + if (reason is ConnectException || reason is UnknownHostException) ": ${reason.message}" else "", cause = e)
        }
    }

    private fun kindOf(status: Int, message: String): Kind = when (status) {
        401, 402, 403, 404 -> Kind.MISCONFIGURED
        408, 504 -> Kind.TIMEOUT
        429 -> Kind.RATE_LIMITED
        in 400..499 -> when {
            BUDGET_ERROR.containsMatchIn(message) -> Kind.MISCONFIGURED // LiteLLM answers 400 when the budget of a key is used up
            CONTEXT_ERROR.containsMatchIn(message) -> Kind.CONTEXT_TOO_LONG
            else -> Kind.REJECTED
        }
        else -> Kind.UNAVAILABLE
    }

    override fun destroy() {
        if (lazyClient.isInitialized()) client.close()
        if (http.isInitialized()) http.value.shutdownNow()
    }

    private companion object {
        const val TRUST_AFTER_REASONING = 20
        val PAUSES_BEFORE_RETRY = listOf(Duration.ofSeconds(1), Duration.ofSeconds(4))

        /** In characters, reasoning included. A model that repeats itself or was talked into it may never end. */
        const val MAX_ANSWER = 200_000
        val ERROR_CODE = Regex("[a-z0-9_]{1,40}")
        val BUDGET_ERROR = Regex("budget.{0,20}exceeded|exceeded.{0,40}(budget|quota)|insufficient.{0,10}(quota|credit|balance|funds)", RegexOption.IGNORE_CASE)
        val CONTEXT_ERROR = Regex("context.{0,20}(length|window|size)|maximum context|too many tokens|prompt is too long", RegexOption.IGNORE_CASE)
    }
}
