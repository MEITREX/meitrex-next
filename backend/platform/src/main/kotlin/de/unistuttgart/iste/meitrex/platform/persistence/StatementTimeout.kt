package de.unistuttgart.iste.meitrex.platform.persistence

import org.springframework.jdbc.datasource.DelegatingDataSource
import java.sql.Connection
import java.time.Duration
import java.util.Collections
import java.util.WeakHashMap
import javax.sql.DataSource

/**
 * Lets Postgres stop statements that take too long, but only those of requests to the API, see [applyWhile]. Migrations,
 * jobs, listeners and the ingestion of documents run on threads of their own and may take their time.
 */
class StatementTimeout(source: DataSource, private val timeout: Duration) : DelegatingDataSource(source) {
    /** Connections to Postgres that have the timeout. Kept, so that only a connection that changes hands costs a statement. */
    private val limited = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Connection, Boolean>()))

    override fun getConnection(): Connection {
        val connection = super.getConnection()
        try {
            val physical = connection.unwrap(Connection::class.java)
            val isLimited = physical in limited
            if (isRequest.get() && !isLimited) {
                connection.run("set statement_timeout = ${timeout.toMillis()}")
                limited += physical
            } else if (!isRequest.get() && isLimited) {
                connection.run("reset statement_timeout")
                limited -= physical
            }
            return connection
        } catch (e: Exception) {
            connection.close()
            throw e
        }
    }

    private fun Connection.run(sql: String) {
        createStatement().use { it.execute(sql) }
    }

    companion object {
        private val isRequest: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

        /** The connections that this thread gets during [action] have the timeout. */
        fun applyWhile(action: () -> Unit) {
            isRequest.set(true)
            try {
                action()
            } finally {
                isRequest.remove()
            }
        }
    }
}
