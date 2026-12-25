package de.unistuttgart.iste.meitrex.platform.security

import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.hasAtLeastPermissionsOf
import org.springframework.boot.graphql.autoconfigure.GraphQlProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.graphql.server.WebGraphQlHandler
import org.springframework.graphql.server.webmvc.GraphQlWebSocketHandler
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.scheduling.TaskScheduler
import org.springframework.stereotype.Component
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.WebSocketSession
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ScheduledFuture

/** `graphql-ws` clients reconnect after this code, asking for a new token; most other codes are final for them. */
val TOKEN_EXPIRED = CloseStatus(4403, "Token expired")

/** The same code, so that clients connect again and subscribe with the rights they have now. */
val RIGHTS_CHANGED = CloseStatus(4403, "Rights changed")

/** Final for `graphql-ws` clients. */
val ACCOUNT_DELETED = CloseStatus(4401, "ACCOUNT_DELETED")

/** Clients try again with growing waits, so a tab gets its connection once others are closed. */
val TOO_MANY_CONNECTIONS = CloseStatus(1013, "Too many open connections")

/**
 * Open WebSocket connections. Each one ends with its token, or after [MAX_AGE] if the token is valid for longer: what a
 * subscription may see is decided when it starts, so it has to start anew from time to time.
 */
@Component
class WebSocketSessions(private val scheduler: TaskScheduler, private val web: WebProperties) {
    private class Connection(val socket: WebSocketSession) {
        var userId: UUID? = null
        var end: ScheduledFuture<*>? = null
    }

    private val open = HashMap<String, Connection>()

    fun opened(session: WebSocketSession) {
        synchronized(open) { open[session.id] = Connection(session) }
    }

    fun closed(session: WebSocketSession) {
        remove(session.id)
    }

    /** False if the user has too many connections already. */
    fun signedIn(sessionId: String, userId: UUID, tokenExpiry: Instant): Boolean = synchronized(open) {
        val connection = open[sessionId] ?: return true // closed in the meantime
        if (open.values.count { it.userId == userId } >= web.maxConnectionsPerUser) return false
        connection.userId = userId
        connection.end = scheduler.schedule({ close(sessionId, TOKEN_EXPIRED) }, minOf(tokenExpiry, Instant.now() + MAX_AGE))
        true
    }

    fun close(sessionId: String, status: CloseStatus) {
        remove(sessionId)?.socket?.close(status)
    }

    fun closeAll(userId: UUID, status: CloseStatus) {
        synchronized(open) { open.filterValues { it.userId == userId }.keys.toList() }.forEach { close(it, status) }
    }

    private fun remove(sessionId: String): Connection? =
        synchronized(open) { open.remove(sessionId) }?.also { it.end?.cancel(false) }

    private companion object {
        val MAX_AGE: Duration = Duration.ofMinutes(15)
    }
}

/**
 * Ends the subscriptions of people who have lost rights. An event reaches one replica only; connections to the others end
 * with their token.
 */
@Component
class LostRights(private val sockets: WebSocketSessions) {
    @ApplicationModuleListener
    fun on(event: UserCourseMembershipChangedEvent) {
        val previous = event.previousRole ?: return
        if (event.newRole?.hasAtLeastPermissionsOf(previous) != true) sockets.closeAll(event.userId, RIGHTS_CHANGED)
    }

    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        if (event.courseId == null) sockets.closeAll(event.userId, ACCOUNT_DELETED)
    }
}

@Configuration
class WebSocketConfiguration {
    @Bean
    @Suppress("UNCHECKED_CAST")
    fun graphQlWebSocketHandler(
        handler: WebGraphQlHandler,
        properties: GraphQlProperties,
        json: JsonMapper,
        web: WebProperties,
        sessions: WebSocketSessions,
    ): GraphQlWebSocketHandler = TrackedWebSocketHandler(
        handler, JacksonJsonHttpMessageConverter(json) as HttpMessageConverter<Any>, properties, web.origins, sessions,
    )
}

private class TrackedWebSocketHandler(
    handler: WebGraphQlHandler,
    converter: HttpMessageConverter<Any>,
    properties: GraphQlProperties,
    origins: List<String>,
    private val sessions: WebSocketSessions,
) : GraphQlWebSocketHandler(
    handler, converter, properties.websocket.connectionInitTimeout, properties.websocket.keepAlive,
    // browsers do not apply CORS to WebSockets, so the server checks where a page comes from; without this it refuses all of them
    CorsConfiguration().apply { allowedOrigins = origins },
) {
    override fun afterConnectionEstablished(session: WebSocketSession) {
        sessions.opened(session)
        super.afterConnectionEstablished(session)
    }

    override fun afterConnectionClosed(session: WebSocketSession, closeStatus: CloseStatus) {
        sessions.closed(session)
        super.afterConnectionClosed(session, closeStatus)
    }
}
