package de.unistuttgart.iste.meitrex.programming.git

import de.unistuttgart.iste.meitrex.programming.now
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Deletes repositories from the volume. What has to go is written down in the transaction that deletes the row, or before
 * files are created, so nothing is left behind if the application stops in between.
 */
@Component
class RepositoryRemoval(private val jdbc: JdbcClient, private val storage: GitStorage) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Deletes the rows and with them everything that belongs to the repositories. The files follow with [run]. */
    fun delete(condition: String, parameters: Map<String, Any>) {
        jdbc.sql(
            """with gone as (delete from programming.repository where $condition returning id)
               insert into programming.repository_removal (repository_id, due_at) select id, :now from gone
               on conflict (repository_id) do update set due_at = excluded.due_at""",
        ).params(parameters).param("now", now()).update()
    }

    /** To call before the files of new repositories are created: without a row an hour later, they are deleted. */
    fun expect(ids: Collection<UUID>) = ids.forEach { note(it, now().plusHours(1)) }

    private fun note(id: UUID, dueAt: OffsetDateTime) {
        jdbc.sql("insert into programming.repository_removal (repository_id, due_at) values (:id, :due)").param("id", id).param("due", dueAt).update()
    }

    /** What is in use, for example by a push, stays for the next time. */
    fun run() {
        jdbc.sql("delete from programming.repository_removal n using programming.repository r where r.id = n.repository_id and n.due_at <= :now")
            .param("now", now()).update()
        jdbc.sql("select repository_id from programming.repository_removal where due_at <= :now").param("now", now()).query(UUID::class.java).list().filterNotNull()
            .forEach { id ->
                try {
                    if (storage.delete(id)) jdbc.sql("delete from programming.repository_removal where repository_id = :id").param("id", id).update()
                } catch (e: Exception) {
                    log.error("Could not delete repository {} from the volume", id, e)
                }
            }
    }
}
