package de.unistuttgart.iste.meitrex.smoke

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.AccountDeletedException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.security.Turns
import de.unistuttgart.iste.meitrex.platform.security.WebProperties
import de.unistuttgart.iste.meitrex.platform.security.WebSocketSessions
import de.unistuttgart.iste.meitrex.testing.ModuleTestConfiguration
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.TaskScheduler
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.web.filter.FormContentFilter
import org.springframework.web.socket.WebSocketSession
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.net.http.WebSocketHandshakeException
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** What only shows on a real port: limits per request and the life of a WebSocket. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "meitrex.graphql.max-result-nodes=50", "meitrex.web.allowed-clients=frontend", "meitrex.web.allowed-origins=https://other.example",
        "meitrex.web.max-request-size=100KB", "meitrex.web.max-parallel-requests=2", "meitrex.web.max-connections-per-user=2",
        "meitrex.web.statement-timeout=1s", "spring.datasource.hikari.maximum-pool-size=1",
    ],
)
@Import(ModuleTestConfiguration::class)
class WebTest(
    @Autowired val clientValidator: OAuth2TokenValidator<Jwt>,
    @Autowired val events: DomainEvents,
    @Autowired val resolvers: SmokeResolvers,
    @Autowired val jdbc: JdbcTemplate,
    @Autowired val turns: Turns,
    @Autowired val filters: ObjectProvider<FormContentFilter>,
) {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    @MockkBean
    lateinit var decoder: JwtDecoder

    @LocalServerPort
    var port = 0

    private val http = HttpClient.newHttpClient()
    private val user = UUID.randomUUID()

    private fun token(client: String = "frontend", seconds: Long = 60, subject: UUID = user): Jwt = Jwt.withTokenValue("token").header("alg", "none")
        .subject(subject.toString()).claim("azp", client).expiresAt(Instant.now().plusSeconds(seconds)).build()

    /** In these tests the token is the id of the user. */
    @BeforeEach
    fun signedIn() {
        every { users.nickname(any(), any()) } returns "nick"
        every { courses.membershipsOfUser(any()) } returns emptyList()
        every { courses.coursesByIds(any()) } returns emptyList()
        every { decoder.decode(any()) } answers { token(subject = UUID.fromString(firstArg())) }
    }

    private fun request(body: HttpRequest.BodyPublisher, person: UUID = user, accept: String = "application/json") = HttpRequest.newBuilder(URI("http://localhost:$port/graphql"))
        .header("Authorization", "Bearer $person").header("Content-Type", "application/json").header("Accept", accept).POST(body).build()

    private fun send(request: HttpRequest) = http.send(request, HttpResponse.BodyHandlers.ofString())

    private fun json(document: String) = """{"query":"$document"}"""

    private fun query(document: String): String = send(request(BodyPublishers.ofString(json(document)))).body()

    /** One connection of a browser. */
    private inner class Socket(person: UUID = user) : WebSocket.Listener {
        val messages = LinkedBlockingQueue<String>()
        val closed = CompletableFuture<Pair<Int, String>>()
        private val socket = http.newWebSocketBuilder().subprotocols("graphql-transport-ws")
            .buildAsync(URI("ws://localhost:$port/graphql-ws"), this).get(5, TimeUnit.SECONDS)

        init {
            send("""{"type":"connection_init","payload":{"Authorization":"Bearer $person"}}""")
        }

        fun send(message: String) {
            socket.sendText(message, true).get(5, TimeUnit.SECONDS)
        }

        fun next(): String = messages.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("Nothing arrived")
        fun connected() = also { assertThat(next()).contains("connection_ack") }
        fun subscribe(id: Int) = send("""{"type":"subscribe","id":"$id","payload":{"query":"subscription { proactiveFeedbackAdded(userId: \"$user\") { feedbackText } }"}}""")
        fun closedWith(): Pair<Int, String> = closed.get(10, TimeUnit.SECONDS)
        fun close() {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(5, TimeUnit.SECONDS)
        }

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            messages += data.toString()
            webSocket.request(1)
            return null
        }

        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
            closed.complete(statusCode to reason)
            return null
        }
    }

    @Test
    fun `an answer that grows too large is refused`() {
        assertThat(query("{ __type(name: \\\"Query\\\") { name } }")).contains("\"name\":\"Query\"")
        assertThat(query("{ __schema { types { name } } }")).contains("RESPONSE_TOO_LARGE").doesNotContain("Query")
    }

    @Test
    fun `a request that is too large is refused, whether or not it says so`() {
        fun body(size: Int) = """{"query":"{ __typename }","variables":{"x":"${"x".repeat(size)}"}}""".toByteArray()
        for (publish in listOf<(ByteArray) -> HttpRequest.BodyPublisher>({ BodyPublishers.ofByteArray(it) }, { BodyPublishers.ofInputStream { it.inputStream() } })) {
            assertThat(send(request(publish(body(90_000)))).body()).contains("\"__typename\":\"Query\"")
            val refused = send(request(publish(body(110_000))))
            assertThat(refused.statusCode()).isEqualTo(413)
            assertThat(refused.body()).contains("REQUEST_TOO_LARGE", "at most 100 KB")
        }
        // it would read a form of any size before anybody has signed in
        assertThat(filters.ifAvailable).isNull()
    }

    @Test
    fun `requests of one user take turns, those of others do not wait for them`() {
        val document = json("{ PlayerHexadScoreExists(userId: \\\"$user\\\") }")
        val own = List(5) { http.sendAsync(request(BodyPublishers.ofString(document)), HttpResponse.BodyHandlers.ofString()) }
        await().atMost(Duration.ofSeconds(5)).until { resolvers.running.get() == 2 }
        val other = http.sendAsync(request(BodyPublishers.ofString(document), UUID.randomUUID()), HttpResponse.BodyHandlers.ofString())
        await().atMost(Duration.ofSeconds(5)).until { resolvers.running.get() == 3 }
        Thread.sleep(200)
        assertThat(resolvers.running.get()).isEqualTo(3)
        resolvers.release.countDown()
        assertThat((own + other).map { it.get(5, TimeUnit.SECONDS).body() }).allSatisfy { assertThat(it).contains("true") }
        assertThat(resolvers.most.get()).isEqualTo(3)
    }

    @Test
    fun `a slow statement of a request is stopped, one of a job is not`() {
        assertThat(query("{ countUnread(userId: \\\"$user\\\") }")).contains("TOOK_TOO_LONG")
        jdbc.execute("select pg_sleep(1.5)") // over the same connection, there is only one
        assertThat(query("{ countUnread(userId: \\\"$user\\\") }")).contains("TOOK_TOO_LONG")
    }

    @Test
    fun `subscriptions run over the WebSocket only, and nothing else does`() {
        val subscription = json("subscription { proactiveFeedbackAdded(userId: \\\"$user\\\") { feedbackText } }")
        for (accept in listOf("text/event-stream", "application/json")) {
            assertThat(send(request(BodyPublishers.ofString(subscription), accept = accept)).body()).contains("Subscriptions need the WebSocket").doesNotContain("hello")
        }
        val socket = Socket().connected()
        socket.send("""{"type":"subscribe","id":"1","payload":{"query":"{ __typename }"}}""")
        assertThat(socket.next()).contains("Send queries and mutations with HTTP POST").doesNotContain("Query")
        socket.close()
    }

    @Test
    fun `a WebSocket ends with its token in a way that lets clients reconnect`() {
        every { decoder.decode(any()) } answers { token(seconds = 2) }
        assertThat(Socket().connected().closedWith().first).isEqualTo(4403)
    }

    @Test
    fun `a user has a limited number of connections, and a new one once another is closed`() {
        val first = Socket().connected()
        val second = Socket().connected()
        assertThat(Socket().closedWith().first).isEqualTo(1013)
        Socket(UUID.randomUUID()).connected().close()
        first.close()
        await().atMost(Duration.ofSeconds(5)).ignoreExceptions().until { Socket().connected().close(); true }
        second.close()
    }

    @Test
    fun `a connection has a limited number of subscriptions`() {
        val socket = Socket().connected()
        repeat(50) {
            socket.subscribe(it)
            assertThat(socket.next()).contains("hello")
        }
        socket.subscribe(50)
        assertThat(socket.next()).contains("LIMIT_REACHED")
        assertThat(socket.next()).contains("complete")
        socket.send("""{"type":"complete","id":"7"}""")
        socket.subscribe(51)
        assertThat(socket.next()).contains("hello")
        socket.close()
    }

    @Test
    fun `starting a subscription takes a turn among the requests, a running one does not`() {
        val socket = Socket().connected()
        val others = List(2) { turns.take(user.toString())!! }
        socket.subscribe(1)
        assertThat(socket.messages.poll(500, TimeUnit.MILLISECONDS)).isNull()
        others[0]()
        assertThat(socket.next()).contains("hello")
        val another = CompletableFuture.supplyAsync { turns.take(user.toString()) }.get(5, TimeUnit.SECONDS)!!
        another()
        others[1]()
        socket.close()
    }

    @Test
    fun `a statement at the start of a subscription is stopped, too`() {
        val socket = Socket().connected()
        socket.send("""{"type":"subscribe","id":"1","payload":{"query":"subscription { tutorTurn(turnId: \"$user\") { __typename } }"}}""")
        assertThat(socket.next()).contains("TOOK_TOO_LONG")
        socket.close()
    }

    @Test
    fun `who loses rights has to connect again`() {
        val socket = Socket().connected()
        val other = Socket(UUID.randomUUID()).connected()
        fun change(from: UserRoleInCourse?, to: UserRoleInCourse?) = events.publish(UserCourseMembershipChangedEvent(user, UUID.randomUUID(), from, to))
        change(null, UserRoleInCourse.STUDENT)
        change(UserRoleInCourse.STUDENT, UserRoleInCourse.TUTOR)
        Thread.sleep(300)
        assertThat(socket.closed).isNotDone
        change(UserRoleInCourse.TUTOR, UserRoleInCourse.STUDENT)
        assertThat(socket.closedWith()).isEqualTo(4403 to "Rights changed")

        val again = Socket().connected()
        change(UserRoleInCourse.STUDENT, null)
        assertThat(again.closedWith().first).isEqualTo(4403)

        val last = Socket().connected()
        events.publish(UserDataDeletionEvent(user, courseId = UUID.randomUUID()))
        events.publish(UserDataDeletionEvent(user, courseId = null))
        assertThat(last.closedWith()).isEqualTo(4401 to "ACCOUNT_DELETED")
        assertThat(other.closed).isNotDone
        other.close()
    }

    @Test
    fun `a token that is still valid does not help after the account has been deleted`() {
        every { users.nickname(any(), any()) } throws AccountDeletedException()
        assertThat(query("{ __typename }")).contains("\"code\":\"ACCOUNT_DELETED\"").doesNotContain("Query")
        assertThat(Socket().closedWith()).isEqualTo(4401 to "ACCOUNT_DELETED")
    }

    @Test
    fun `browsers open a WebSocket from our own pages only`() {
        fun connect(origin: String) = HttpClient.newHttpClient().newWebSocketBuilder().subprotocols("graphql-transport-ws").header("Origin", origin)
            .buildAsync(URI("ws://localhost:$port/graphql-ws"), object : WebSocket.Listener {})
        listOf("http://localhost:3005", "https://other.example").forEach { connect(it).get(5, TimeUnit.SECONDS).abort() }
        assertThatThrownBy { connect("https://evil.example").get(5, TimeUnit.SECONDS) }.hasCauseInstanceOf(WebSocketHandshakeException::class.java)
    }

    @Test
    fun `tokens of other clients of the realm and ID tokens are refused`() {
        fun isAccepted(token: Jwt) = !clientValidator.validate(token).hasErrors()
        assertThat(isAccepted(token())).isTrue()
        assertThat(isAccepted(token("other"))).isFalse()
        val idToken = Jwt.withTokenValue("token").header("alg", "none").claim("azp", "frontend").claim("typ", "ID").build()
        assertThat(isAccepted(idToken)).isFalse()
        assertThatThrownBy { WebProperties(allowedClients = emptyList()) }.hasMessageContaining("MEITREX_OIDC_CLIENTS")
    }

    @Test
    fun `a connection that is closed leaves no task behind`() {
        val task = mockk<ScheduledFuture<*>>(relaxed = true)
        val scheduler = mockk<TaskScheduler> { every { schedule(any(), any<Instant>()) } returns task }
        val session = mockk<WebSocketSession> { every { id } returns "1" }
        val sessions = WebSocketSessions(scheduler, WebProperties())
        sessions.opened(session)
        sessions.signedIn("1", user, Instant.now().plusSeconds(3600))
        verify { scheduler.schedule(any(), match<Instant> { it < Instant.now().plusSeconds(1000) }) }
        sessions.closed(session)
        verify { task.cancel(false) }
    }
}
