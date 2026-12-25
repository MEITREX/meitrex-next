package de.unistuttgart.iste.meitrex.notification

import de.unistuttgart.iste.meitrex.generated.dto.NotificationData
import org.postgresql.PGConnection
import org.slf4j.LoggerFactory
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import reactor.core.publisher.Flux
import reactor.core.publisher.FluxSink
import java.sql.DriverManager
import java.sql.SQLException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Passes new notifications to the users connected to this replica. Postgres tells every replica about each stored
 * notification (LISTEN/NOTIFY), so it does not matter which one stored it. The connection is not from the pool, because
 * it is held for as long as the application runs.
 */
@Component
class LiveNotifications(private val repository: NotificationRepository, private val database: JdbcConnectionDetails) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)
    private val subscribers = ConcurrentHashMap<UUID, List<FluxSink<NotificationData>>>()

    @Volatile
    private var listener: Thread? = null

    fun stream(userId: UUID): Flux<NotificationData> = Flux.create { sink ->
        subscribers.merge(userId, listOf(sink)) { present, new -> present + new }
        sink.onDispose { subscribers.computeIfPresent(userId) { _, present -> (present - sink).ifEmpty { null } } }
    }

    override fun start() {
        listener = Thread.ofPlatform().daemon().name("live-notifications").start(::listenUntilStopped)
    }

    override fun stop() {
        val stopping = listener ?: return
        listener = null
        stopping.interrupt()
        stopping.join(Duration.ofSeconds(3))
    }

    override fun isRunning() = listener != null

    private fun listenUntilStopped() {
        try {
            while (!Thread.currentThread().isInterrupted) {
                try {
                    listen()
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    log.warn("Live notifications are interrupted, connecting again", e)
                    Thread.sleep(Duration.ofSeconds(5))
                }
            }
        } catch (_: InterruptedException) {
            // stopped while waiting to connect again
        }
    }

    private fun listen() = DriverManager.getConnection(database.jdbcUrl, database.username, database.password).use { connection ->
        connection.createStatement().use { it.execute("listen ${NotificationRepository.CHANNEL}") }
        val postgres = connection.unwrap(PGConnection::class.java)
        while (!Thread.currentThread().isInterrupted) {
            val received = postgres.getNotifications(1_000)
            if (received.isNullOrEmpty() && !connection.isValid(5)) throw SQLException("The connection is lost")
            received?.forEach { deliver(UUID.fromString(it.parameter)) }
        }
    }

    private fun deliver(id: UUID) {
        val connected = subscribers.keys.toList()
        if (connected.isEmpty()) return
        repository.findForUsers(id, connected).forEach { (userId, notification) ->
            subscribers[userId]?.forEach { it.next(notification) }
        }
    }
}
