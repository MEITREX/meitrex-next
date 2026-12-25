package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.uuid
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID

enum class JobKind(val priority: Int, val heavy: Boolean = false) {
    PROACTIVE_FEEDBACK(1),
    ASSESSMENT(5),
    MEDIA(10, heavy = true),
    LINK(20),
    REEMBED(50),
}

class Job(val id: UUID, val kind: JobKind, val subjectId: UUID, val payload: JsonNode, val attempt: Int, val leaseToken: UUID)

/** Another worker has taken over; nothing this one still does may have an effect. */
class LeaseLostException : RuntimeException("The lease of the job is lost")

/**
 * Work that must survive a restart. A worker holds a job by a lease; every change it makes goes through [write], which
 * checks the lease in the same transaction.
 */
@Component
class JobQueue(
    private val jdbc: JdbcClient,
    private val json: JsonMapper,
    private val transaction: TransactionTemplate,
    private val properties: AiProperties,
) {
    /** Queues work on [subjectId], or repeats it if it is running already. */
    fun enqueue(kind: JobKind, subjectId: UUID, payload: Map<String, Any?> = emptyMap(), priority: Int = kind.priority) {
        transaction.executeWithoutResult {
            jdbc.sql("delete from ai.job where kind = :kind and subject_id = :subject and state in ('DONE', 'FAILED')")
                .param("kind", kind.name).param("subject", subjectId).update()
            jdbc.sql(
                """insert into ai.job (id, kind, subject_id, payload, priority) values (:id, :kind, :subject, :payload::jsonb, :priority)
                   on conflict (kind, subject_id) where state in ('QUEUED', 'RUNNING') do update set
                       payload = ai.job.payload || excluded.payload, priority = least(ai.job.priority, excluded.priority),
                       rerun = ai.job.state = 'RUNNING', run_after = now(),
                       attempt = case when ai.job.state = 'RUNNING' then ai.job.attempt else 0 end""",
            ).param("id", UUID.randomUUID()).param("kind", kind.name).param("subject", subjectId)
                .param("payload", json.writeValueAsString(payload)).param("priority", priority).update()
        }
    }

    fun claim(heavy: Boolean): Job? {
        giveUpCrashed()
        val token = UUID.randomUUID()
        return jdbc.sql(
            """update ai.job set state = 'RUNNING', attempt = attempt + 1, lease_token = :token, lease_until = now() + :lease * interval '1 second'
               where id = (select id from ai.job
                           where kind = any(:kinds::text[]) and (state = 'QUEUED' and run_after <= now() or state = 'RUNNING' and lease_until < now())
                           order by priority, created_at for update skip locked limit 1)
               returning id, kind, subject_id, payload::text, attempt""",
        ).param("token", token).param("lease", LEASE.toSeconds())
            .param("kinds", JobKind.entries.filter { it.heavy == heavy }.joinToString(",", "{", "}"))
            .query { rs, _ ->
                Job(rs.uuid("id"), JobKind.valueOf(rs.getString("kind")), rs.uuid("subject_id"), json.readTree(rs.getString("payload")), rs.getInt("attempt"), token)
            }.optional().orElse(null)
    }

    /** A job that ends its process each time, for example for lack of memory, never gets to report a failure. */
    private fun giveUpCrashed() {
        jdbc.sql(
            """update ai.job set state = case when rerun then 'QUEUED' else 'FAILED' end, attempt = case when rerun then 0 else attempt end, run_after = now(),
                   $RERUN_AT_THE_END, rerun = false, lease_token = null, lease_until = null, finished_at = now(),
                   error_code = 'CRASHED', error_detail = 'The process ended while it worked on this, in attempt ' || attempt || '.'
               where state = 'RUNNING' and lease_until < now() and attempt >= :max""",
        ).param("max", properties.ingestion.maxAttempts).update()
    }

    fun extendLease(job: Job): Boolean = jdbc.sql("update ai.job set lease_until = now() + :lease * interval '1 second' where id = :id and lease_token = :token and state = 'RUNNING'")
        .param("lease", LEASE.toSeconds()).param("id", job.id).param("token", job.leaseToken).update() == 1

    /** Runs [block] in a transaction that only commits if [job] still belongs to this worker. */
    fun <T> write(job: Job, stage: String, block: () -> T): T = transaction.execute {
        val held = jdbc.sql(
            "update ai.job set stage = :stage, lease_until = now() + :lease * interval '1 second' where id = :id and lease_token = :token and state = 'RUNNING'",
        ).param("stage", stage).param("lease", LEASE.toSeconds()).param("id", job.id).param("token", job.leaseToken).update()
        if (held == 0) throw LeaseLostException()
        block()
    }

    fun removeFromPayload(job: Job, key: String) {
        jdbc.sql("update ai.job set payload = payload - :key where id = :id").param("key", key).param("id", job.id).update()
    }

    fun finish(job: Job) = end(job, "DONE", null, null)

    fun fail(job: Job, code: String, detail: String?) = end(job, "FAILED", code, detail)

    private fun end(job: Job, state: String, code: String?, detail: String?) {
        jdbc.sql(
            """update ai.job set state = case when rerun then 'QUEUED' else :state end, attempt = case when rerun then 0 else attempt end,
                   $RERUN_AT_THE_END, rerun = false, lease_token = null, lease_until = null, finished_at = now(), error_code = :code, error_detail = :detail
               where id = :id and lease_token = :token""",
        ).param("state", state).param("code", code).param("detail", detail?.take(1000)).param("id", job.id).param("token", job.leaseToken).update()
    }

    /**
     * Puts the job back. [counts] is false if the job itself is not to blame, for example because a server is busy.
     * If it was queued again meanwhile, it is a new job that owes nothing to this failure.
     */
    fun retry(job: Job, code: String, detail: String?, delay: Duration?, counts: Boolean) {
        if (counts && job.attempt >= properties.ingestion.maxAttempts) return fail(job, code, detail)
        val wait = maxOf(delay ?: Duration.ZERO, if (counts) BACKOFF[(job.attempt - 1).coerceIn(BACKOFF.indices)] else Duration.ofSeconds(30))
        jdbc.sql(
            """update ai.job set state = 'QUEUED', attempt = case when rerun then 0 else attempt - :uncounted end,
                   run_after = case when rerun then now() else now() + :wait * interval '1 second' end, $RERUN_AT_THE_END, rerun = false,
                   lease_token = null, lease_until = null, error_code = :code, error_detail = :detail
               where id = :id and lease_token = :token""",
        ).param("uncounted", if (counts) 0 else 1).param("wait", wait.toSeconds()).param("code", code).param("detail", detail?.take(1000))
            .param("id", job.id).param("token", job.leaseToken).update()
    }

    private companion object {
        /** Whoever repeats a job over and over must not stay in front of the others. */
        const val RERUN_AT_THE_END = "created_at = case when rerun then now() else created_at end"
        val LEASE: Duration = Duration.ofSeconds(60)
        val BACKOFF: List<Duration> = listOf(Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10), Duration.ofHours(1))
    }
}
