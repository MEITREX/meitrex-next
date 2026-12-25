package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.DocprocProperties
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

class DocprocException(val code: String, message: String, val retryable: Boolean, val retryAfter: Duration? = null) : RuntimeException(message)

/** Client of services/docproc; the contract is in docs/design/ai-and-documents.md, section 9. */
@Component
class DocprocClient(private val properties: DocprocProperties, private val json: JsonMapper) : DisposableBean {
    private val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build()

    val enabled get() = properties.enabled

    fun isReachable(): Boolean = enabled && runCatching {
        val request = HttpRequest.newBuilder(uri("/readyz")).timeout(Duration.ofSeconds(2)).build()
        http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
    }.getOrDefault(false)

    /** Hands every line but heartbeats to [onLine] in the calling thread and returns the last one, `done`. */
    fun stream(path: String, body: Map<String, Any?>, onLine: (JsonNode) -> Unit): JsonNode {
        val request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(60))
            .header("Content-Type", "application/json").header("Authorization", "Bearer ${properties.token}")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build()
        val response = try {
            http.send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: IOException) {
            throw DocprocException("DOCPROC_UNREACHABLE", e.message ?: e.javaClass.simpleName, retryable = true)
        }
        response.body().use { stream ->
            if (response.statusCode() != 200) {
                val retryAfter = response.headers().firstValue("Retry-After").orElse(null)?.toLongOrNull()?.let(Duration::ofSeconds)
                throw error(stream.readNBytes(64 * 1024).decodeToString(), response.statusCode(), retryAfter)
            }
            return readLines(stream, onLine)
        }
    }

    /** Reads in another thread, because a socket that has gone silent can only be given up from outside. */
    private fun readLines(stream: InputStream, onLine: (JsonNode) -> Unit): JsonNode {
        val lines = ArrayBlockingQueue<Result<String?>>(4)
        val reader = Thread.ofVirtual().name("docproc-reader").start {
            try {
                val input = BufferedInputStream(stream, 64 * 1024)
                do {
                    val line = input.readLimitedLine()
                    lines.put(Result.success(line))
                } while (line != null)
            } catch (e: IOException) {
                runCatching { lines.put(Result.failure(e)) }
            } catch (_: InterruptedException) {
                // the consumer has given up
            }
        }
        try {
            while (true) {
                val line = lines.poll(SILENCE.toSeconds(), TimeUnit.SECONDS) ?: throw DocprocException("STREAM_SILENT", "docproc sent nothing for $SILENCE", retryable = true)
                val text = line.getOrElse { throw DocprocException("STREAM_BROKEN", it.message ?: "broken stream", retryable = true) }
                    ?: throw DocprocException("STREAM_BROKEN", "The stream ended early", retryable = true)
                if (text.isBlank()) continue
                val node = try {
                    json.readTree(text)
                } catch (_: JacksonException) {
                    throw DocprocException("STREAM_BROKEN", "A line is not JSON", retryable = true)
                }
                when (node.path("type").asString("")) {
                    "heartbeat" -> Unit
                    "done" -> return node
                    "error" -> throw error(text, 500, null)
                    else -> onLine(node)
                }
            }
        } finally {
            reader.interrupt()
        }
    }

    private fun InputStream.readLimitedLine(): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = read()
            if (byte < 0) return if (line.size() == 0) null else line.toString(Charsets.UTF_8)
            if (byte == '\n'.code) return line.toString(Charsets.UTF_8)
            if (line.size() >= MAX_LINE) throw IOException("A line is longer than $MAX_LINE bytes")
            line.write(byte)
        }
    }

    private fun error(body: String, status: Int, retryAfter: Duration?): DocprocException {
        val node = runCatching { json.readTree(body) }.getOrNull()
        val code = node?.path("code")?.asString("").orEmpty().ifEmpty { "HTTP_$status" }
        val retryable = node?.get("retryable")?.asBoolean() ?: (status >= 500)
        return DocprocException(code, node?.path("message")?.asString("").orEmpty(), retryable, retryAfter)
    }

    private fun uri(path: String) = URI(properties.url.trimEnd('/') + path)

    override fun destroy() = http.shutdownNow()

    private companion object {
        val SILENCE: Duration = Duration.ofSeconds(45)
        const val MAX_LINE = 32 * 1024 * 1024
    }
}
