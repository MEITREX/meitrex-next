package de.unistuttgart.iste.meitrex.ai.fake

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Sends prepared lines in the format of services/docproc. */
class FakeDocproc : AutoCloseable {
    private val json = JsonMapper()
    val requests = CopyOnWriteArrayList<Pair<String, JsonNode>>()
    @Volatile var lines: List<String> = emptyList()
    @Volatile var status = 200
    @Volatile var matches: List<String> = listOf(DONE)

    private val server = HttpServer.create(InetSocketAddress(0), 0).apply {
        executor = Executors.newVirtualThreadPerTaskExecutor()
        createContext("/v1/documents") { stream(it) { lines } }
        createContext("/v1/media") { stream(it) { lines } }
        createContext("/v1/matches") { stream(it) { matches } }
        createContext("/readyz") { exchange -> exchange.use { it.sendResponseHeaders(200, -1) } }
        start()
    }
    val url = "http://localhost:${server.address.port}"

    private fun stream(exchange: HttpExchange, content: () -> List<String>) = exchange.use {
        requests += exchange.requestURI.path to json.readTree(exchange.requestBody.readBytes())
        exchange.sendResponseHeaders(status, 0)
        exchange.responseBody.write(content().joinToString("") { "$it\n" }.toByteArray())
    }

    fun reset() {
        requests.clear()
        lines = emptyList()
        status = 200
        matches = listOf(DONE)
    }

    /** A page without text comes with a picture, as docproc does with image.when = NO_TEXT. */
    fun document(vararg pages: String, converted: Boolean = false, end: String? = DONE) {
        lines = listOf("""{"type":"meta","kind":"DOCUMENT","pageCount":${pages.size},"converted":$converted,"pdfBytes":1}""") +
            pages.mapIndexed { index, text ->
                """{"type":"page","index":$index,"width":960.0,"height":540.0,"text":${json.writeValueAsString(text)},"title":null,"thumbnail":$PICTURE,
                   "image":${if (text.isBlank()) PICTURE else "null"},"features":"$FEATURES","warnings":[]}""".replace(Regex("\n\\s+"), "")
            } + listOfNotNull("""{"type":"heartbeat"}""", end)
    }

    /** Two segments of 30 seconds, each with its own piece of sound. */
    fun video() {
        lines = listOf("""{"type":"meta","kind":"VIDEO","durationSeconds":60.0,"hasVideo":true,"hasAudio":true}""") +
            (0..1).flatMap {
                val time = """"index":$it,"startSeconds":${it * 30}.0,"endSeconds":${it * 30 + 30}.0"""
                listOf(
                    """{"type":"audio",$time,"silent":false,"contentType":"audio/ogg","data":"${data("sound $it")}"}""",
                    """{"type":"segment",$time,"thumbnail":$PICTURE,"image":$PICTURE,"features":"$FEATURES"}""",
                )
            } + DONE
    }

    override fun close() = server.stop(0)

    companion object {
        const val DONE = """{"type":"done","seconds":1.0,"warnings":[]}"""
        private fun data(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())
        private val FEATURES = data("features")
        private val PICTURE = """{"contentType":"image/jpeg","width":640,"height":360,"data":"${data("picture")}"}"""
    }
}
