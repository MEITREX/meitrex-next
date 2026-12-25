package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.AssignmentProperties
import de.unistuttgart.iste.meitrex.generated.dto.UmlEvaluationStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.UUID

/** A solution this replica may evaluate until its lease ends. */
data class UmlEvaluationClaim(val solutionId: UUID, val token: UUID, val attempt: Int)

/**
 * Solutions waiting for evaluation, one row each. A claim hands a row to one replica for a limited time; when the time is
 * over because the replica died, another may claim it. A result only counts while the claim is still the current one.
 */
@Component
class UmlEvaluationQueue(private val jdbc: JdbcTemplate, properties: AssignmentProperties) {
    private val config = properties.uml

    /** No effect if the solution is already waiting or being evaluated. */
    fun enqueue(solutionId: UUID) {
        jdbc.update(
            """insert into assignment.uml_evaluation_job (solution_id, status, attempts, due_at) values (?, 'ENQUEUED', 0, now())
               on conflict (solution_id) do update set status = 'ENQUEUED', attempts = 0, due_at = now(), claim = null
               where uml_evaluation_job.status in ('DONE', 'FAILED')""",
            solutionId,
        )
    }

    /** Drops whatever waits or runs for earlier attempts: only the latest one is evaluated. */
    fun supersede(submissionId: UUID, latest: UUID) {
        jdbc.update(
            """delete from assignment.uml_evaluation_job j using assignment.uml_solution s
               where s.id = j.solution_id and s.submission_id = ? and s.id <> ? and j.status in ('ENQUEUED', 'PROCESSING')""",
            submissionId, latest,
        )
    }

    fun claim(): UmlEvaluationClaim? = jdbc.query(
        """update assignment.uml_evaluation_job set status = 'PROCESSING', attempts = attempts + 1, claim = ?, due_at = now() + ? * interval '1 ms'
           where solution_id = (
               select solution_id from assignment.uml_evaluation_job where status in ('ENQUEUED', 'PROCESSING') and due_at <= now()
               and attempts < ? order by due_at limit 1 for update skip locked
           ) returning solution_id, claim, attempts""",
        { row, _ -> UmlEvaluationClaim(row.getObject(1, UUID::class.java), row.getObject(2, UUID::class.java), row.getInt(3)) },
        UUID.randomUUID(), config.lease.toMillis(), config.maxAttempts,
    ).firstOrNull()

    /** Keeps the claims this replica still works on, however long the model takes. */
    fun renew(claims: Collection<UmlEvaluationClaim>) {
        if (claims.isEmpty()) return
        jdbc.update(
            "update assignment.uml_evaluation_job set due_at = now() + ? * interval '1 ms' where claim = any (?)",
            config.lease.toMillis(), claims.map { it.token }.toTypedArray(),
        )
    }

    /** Gives up evaluations whose last attempt was lost with its replica, and returns their solutions. */
    fun giveUpLost(): List<UUID> = jdbc.query(
        """update assignment.uml_evaluation_job set status = 'FAILED', claim = null
           where status in ('ENQUEUED', 'PROCESSING') and due_at <= now() and attempts >= ? returning solution_id""",
        { row, _ -> row.getObject(1, UUID::class.java) },
        config.maxAttempts,
    )

    /** Takes a solution out of the queue without a result: it waits for a tutor. */
    fun drop(claim: UmlEvaluationClaim) {
        jdbc.update("delete from assignment.uml_evaluation_job where solution_id = ? and claim = ?", claim.solutionId, claim.token)
    }

    /** False if the claim is no longer valid; the result must then be dropped. */
    fun finish(claim: UmlEvaluationClaim) = update(claim, UmlEvaluationStatus.DONE, Duration.ZERO)

    /** Waits for another attempt or gives up. Returns true if it gave up. */
    fun fail(claim: UmlEvaluationClaim): Boolean =
        if (claim.attempt < config.maxAttempts) {
            update(claim, UmlEvaluationStatus.ENQUEUED, config.retryDelay.multipliedBy(claim.attempt.toLong()))
            false
        } else {
            update(claim, UmlEvaluationStatus.FAILED, Duration.ZERO)
        }

    /** Gives a claim back unused, for a replica that shuts down. */
    fun release(claim: UmlEvaluationClaim) {
        jdbc.update(
            "update assignment.uml_evaluation_job set status = 'ENQUEUED', attempts = attempts - 1, claim = null, due_at = now() where solution_id = ? and claim = ?",
            claim.solutionId, claim.token,
        )
    }

    /** A tutor has graded: whatever runs or waits is void. */
    fun settle(solutionId: UUID) {
        jdbc.update("update assignment.uml_evaluation_job set status = 'DONE', claim = null where solution_id = ?", solutionId)
    }

    fun statuses(solutionIds: Collection<UUID>): Map<UUID, UmlEvaluationStatus> {
        if (solutionIds.isEmpty()) return emptyMap()
        val statuses = mutableMapOf<UUID, UmlEvaluationStatus>()
        jdbc.query(
            "select solution_id, status from assignment.uml_evaluation_job where solution_id = any (?)",
            { row -> statuses[row.getObject(1, UUID::class.java)] = UmlEvaluationStatus.valueOf(row.getString(2)) },
            solutionIds.toTypedArray(),
        )
        return statuses
    }

    private fun update(claim: UmlEvaluationClaim, status: UmlEvaluationStatus, delay: Duration) = jdbc.update(
        """update assignment.uml_evaluation_job set status = ?, claim = null, due_at = now() + ? * interval '1 ms'
           where solution_id = ? and claim = ?""",
        status.name, delay.toMillis(), claim.solutionId, claim.token,
    ) == 1
}
