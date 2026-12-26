package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.AiFeatures
import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import de.unistuttgart.iste.meitrex.ai.llm.Models
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.uuid
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.LimitReachedException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/** Staff can have a file processed again if that may change something, and only some times a day: it can take hours and many tokens. */
@Component
class Retries(
    private val queue: JobQueue,
    private val sources: SourceStore,
    private val models: Models,
    private val features: AiFeatures,
    private val settings: SettingsService,
    private val jdbc: JdbcClient,
    private val transaction: TransactionTemplate,
) {
    /** Does nothing if the file is waiting or being processed. */
    fun retry(recordId: UUID, userId: UUID) = transaction.executeWithoutResult {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:record, 14))").param("record", "$recordId").query { _, _ -> true }.single()
        val state = states(listOf(recordId))[recordId]
        if (state == "QUEUED" || state == "RUNNING") return@executeWithoutResult
        val source = sources.source(recordId)
        if (source != null && !mayHelp(state, source)) {
            throw InvalidInputException("Nothing has changed since this file was processed, so the result would be the same.", "NOTHING_TO_RETRY")
        }
        val earlier = jdbc.sql("select count(*) from ai.activity where subject_id = :record and kind = 'RETRY' and at > now() - interval '1 day'")
            .param("record", recordId).query(Long::class.java).single()
        if (settings.isReached(AiSettings.RETRIES_PER_DAY, earlier)) {
            throw LimitReachedException("A file can be processed again ${settings.get(AiSettings.RETRIES_PER_DAY)} times a day. Try again tomorrow, or upload a corrected file.", "RETRY_LIMIT_REACHED")
        }
        jdbc.sql("insert into ai.activity (id, user_id, kind, reserved_tokens, subject_id) values (gen_random_uuid(), :user, 'RETRY', 0, :record)")
            .param("user", userId).param("record", recordId).update()
        // otherwise what is there stays, and only the missing parts are paid for
        val startsOver = source != null && source.generation > 0 && (hasNewSetup(source) || source.warnings.any { isLoss(it) && !it.endsWith("_FAILED") })
        queue.enqueue(JobKind.MEDIA, recordId, if (startsOver) mapOf("force" to true) else emptyMap())
    }

    /** Those of the files for which [retry] may help. */
    fun helpful(recordIds: Collection<UUID>): Set<UUID> {
        val states = states(recordIds)
        val found = sources.sources(recordIds)
        return recordIds.filter { id -> found[id]?.let { mayHelp(states[id], it) } ?: (states[id] == "FAILED") }.toSet()
    }

    private fun mayHelp(state: String?, source: Source) = when (state) {
        "QUEUED", "RUNNING" -> false
        "FAILED" -> true
        else -> source.generation == 0 || source.warnings.any(::isLoss) || hasNewSetup(source)
    }

    /** Whether something went wrong. The other warnings tell what was left out on purpose, or for lack of a model, which [Maintenance] watches. */
    private fun isLoss(warning: String) = LASTING.none { warning.endsWith(it) }

    private fun hasNewSetup(source: Source) = source.processedWith != setup(source.courseIds)

    /** What the result depends on besides the file: the models, as far as the courses of the file use them. */
    fun setup(courseIds: List<UUID>): String = listOf(
        ModelRole.VISION to features::anyModel, ModelRole.TRANSCRIPTION to features::transcription, ModelRole.UTILITY to features::enrichment,
    ).joinToString("\n") { (role, isOn) -> "${role.key} ${models.nameOf(role)?.takeIf { isOn(courseIds) }.orEmpty()}" }

    private fun states(recordIds: Collection<UUID>): Map<UUID, String> =
        jdbc.sql("select subject_id, state from ai.job where kind = 'MEDIA' and subject_id = any(:ids::uuid[])").param("ids", recordIds.toSqlArray())
            .query { rs, _ -> rs.uuid("subject_id") to rs.getString("state") }.list().toMap()

    private companion object {
        val LASTING = listOf("_IGNORED", "_TRUNCATED", "_OFF", "_SKIPPED")
    }
}
