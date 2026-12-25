package de.unistuttgart.iste.meitrex.scenario

import org.springframework.jdbc.datasource.DelegatingDataSource
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Statement
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource

/** Everything that is sent to the database, by Hibernate or by hand. */
class StatementLog {
    private val log = CopyOnWriteArrayList<String>()

    /** What runs during [action], in the whole application. */
    fun during(action: () -> Unit): List<String> {
        log.clear()
        action()
        return log.toList()
    }

    fun watch(source: DataSource): DataSource = object : DelegatingDataSource(source) {
        override fun getConnection() = watch(super.getConnection())
    }

    private fun watch(connection: Connection): Connection = proxy(connection) { name, arguments, result ->
        when (name) {
            "createStatement" -> watch(result as Statement, "")
            "prepareStatement", "prepareCall" -> watch(result as PreparedStatement, arguments.first() as String)
            else -> result
        }
    }

    private inline fun <reified S : Statement> watch(statement: S, prepared: String): S = proxy(statement) { name, arguments, result ->
        val sql = arguments.firstOrNull() as? String ?: prepared
        if (name.startsWith("execute") && "statement_timeout" !in sql) log += sql // that one depends on what used the connection before
        result
    }

    private inline fun <reified T : Any> proxy(target: T, crossinline after: (String, Array<out Any?>, Any?) -> Any?): T =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { _, method, arguments ->
            val given = arguments ?: emptyArray()
            try {
                after(method.name, given, method.invoke(target, *given))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        } as T
}
