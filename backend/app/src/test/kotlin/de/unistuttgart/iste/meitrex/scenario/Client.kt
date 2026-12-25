package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.WebSocket
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

val json = jacksonMapperBuilder().build()
private val http = HttpClient.newHttpClient()

/** One signed-in person with a browser. */
class Client(private val app: Meitrex, val person: Person) {
    val id: UUID get() = person.id

    /** The `data` of the answer; any error fails the test. */
    fun run(document: String, vararg variables: Pair<String, Any?>): JsonNode {
        val answer = send(document, *variables)
        assertThat(answer["errors"]).describedAs("errors for ${person.userName} in ${document.trim()} with ${variables.toMap()}").isNull()
        return answer["data"]
    }

    /** `extensions.exception` of the first error; fails if there is none. */
    fun refusal(document: String, vararg variables: Pair<String, Any?>): String {
        val answer = send(document, *variables)
        val error = answer.at("/errors/0")
        assertThat(error.isMissingNode).describedAs("${person.userName} may $document: $answer").isFalse()
        return error.at("/extensions/exception").asString(error["message"].asString())
    }

    fun send(document: String, vararg variables: Pair<String, Any?>): JsonNode {
        val response = post(document, variables.toMap(), SignIn.token(person))
        assertThat(response.statusCode()).describedAs(response.body()).isEqualTo(200)
        return json.readTree(response.body())
    }

    fun post(document: String, variables: Map<String, Any?>, token: String?) = http.send(
        HttpRequest.newBuilder(URI("http://localhost:${app.port}/graphql"))
            .header("Content-Type", "application/json").header("Accept", "application/graphql-response+json, application/json")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .POST(BodyPublishers.ofString(json.writeValueAsString(mapOf("query" to document, "variables" to variables)))).build(),
        BodyHandlers.ofString(),
    )

    fun subscribe(document: String, vararg variables: Pair<String, Any?>) = Subscription(app.port, SignIn.token(person), document, variables.toMap())
}

fun JsonNode.uuid(pointer: String): UUID = UUID.fromString(at(pointer).asString())
fun JsonNode.text(pointer: String): String = at(pointer).asString()
fun JsonNode.list(pointer: String): List<JsonNode> = at(pointer).also { check(it.isArray) { "No list at $pointer in $this" } }.values().toList()

/** One operation over the protocol graphql-transport-ws. */
class Subscription(port: Int, token: String, document: String, variables: Map<String, Any?>) : WebSocket.Listener, AutoCloseable {
    private val received = LinkedBlockingQueue<JsonNode>()
    private val partial = StringBuilder()
    private var error: JsonNode? = null
    private val socket = http.newWebSocketBuilder().subprotocols("graphql-transport-ws").header("Origin", "http://localhost:3005")
        .buildAsync(URI("ws://localhost:$port/graphql-ws"), this).join()

    init {
        send(mapOf("type" to "connection_init", "payload" to mapOf("Authorization" to "Bearer $token")))
        assertThat(message()["type"].asString()).isEqualTo("connection_ack")
        send(mapOf("type" to "subscribe", "id" to "1", "payload" to mapOf("query" to document, "variables" to variables)))
        // messages are answered in order, so the subscription is active once the pong is here
        send(mapOf("type" to "ping"))
        val answer = message()
        if (answer["type"].asString() == "error") error = answer
        assertThat((if (error == null) answer else message())["type"].asString()).isEqualTo("pong")
    }

    /** The `data` of the next event. */
    fun next(): JsonNode = message().also { assertThat(it["type"].asString()).describedAs(it.toString()).isEqualTo("next") }.at("/payload/data")

    val isRefused get() = error != null

    /** `extensions.exception` of a subscription that is refused. */
    fun refusal(): String = (error ?: message()).let { it.at("/payload/0/extensions/exception").asString(it.toString()) }

    fun assertSilent(during: Duration = Duration.ofSeconds(1)) = assertThat(received.poll(during.toMillis(), TimeUnit.MILLISECONDS)).isNull()

    /** The status with which the server ends the connection. */
    fun closed(): Int = message().also { assertThat(it["type"].asString()).describedAs(it.toString()).isEqualTo("closed") }.at("/code").asInt()

    private fun message() = received.poll(15, TimeUnit.SECONDS) ?: throw AssertionError("Nothing arrived over the WebSocket")

    private fun send(message: Map<String, Any?>) {
        socket.sendText(json.writeValueAsString(message), true).join()
    }

    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
        partial.append(data)
        if (last) {
            received.add(json.readTree(partial.toString()))
            partial.clear()
        }
        webSocket.request(1)
        return null
    }

    override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
        received.add(json.valueToTree(mapOf("type" to "closed", "code" to statusCode, "reason" to reason)))
        return null
    }

    override fun close() {
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "")
    }
}

/** A browser transfers files directly to and from the object store. */
object Storage {
    fun upload(url: String, content: ByteArray, contentType: String) {
        val response = http.send(
            HttpRequest.newBuilder(URI(url)).header("Content-Type", contentType).PUT(BodyPublishers.ofByteArray(content)).build(), BodyHandlers.ofString(),
        )
        assertThat(response.statusCode()).describedAs(response.body()).isEqualTo(200)
    }

    fun download(url: String): ByteArray = http.send(HttpRequest.newBuilder(URI(url)).build(), BodyHandlers.ofByteArray())
        .also { assertThat(it.statusCode()).isEqualTo(200) }.body()
}
