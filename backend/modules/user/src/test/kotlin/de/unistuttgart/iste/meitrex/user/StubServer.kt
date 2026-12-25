package de.unistuttgart.iste.meitrex.user

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** A web server whose answers a test decides. */
class StubServer {
    class Request(val method: String, val path: String, val query: Map<String, String>, val form: Map<String, String>, val authorization: String?)

    class Answer(val status: Int, val body: String = "")

    val requests = CopyOnWriteArrayList<Request>()

    @Volatile
    var handler: (Request) -> Answer = { Answer(404) }

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange -> exchange.use { answer(it) } }
        executor = Executors.newVirtualThreadPerTaskExecutor()
        start()
    }
    val url get() = "http://127.0.0.1:${server.address.port}"

    private fun answer(exchange: HttpExchange) {
        val request = Request(
            exchange.requestMethod, exchange.requestURI.path, decode(exchange.requestURI.rawQuery),
            decode(exchange.requestBody.readAllBytes().decodeToString()), exchange.requestHeaders.getFirst("Authorization"),
        )
        requests += request
        val answer = handler(request)
        val body = answer.body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(answer.status, if (body.isEmpty()) -1 else body.size.toLong())
        if (body.isNotEmpty()) exchange.responseBody.write(body)
    }

    private fun decode(text: String?) = text.orEmpty().split('&').filter { '=' in it }.associate {
        URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
    }
}
