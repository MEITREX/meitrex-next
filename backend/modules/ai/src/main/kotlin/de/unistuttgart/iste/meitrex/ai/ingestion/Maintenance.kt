package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.AiFeatures
import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import de.unistuttgart.iste.meitrex.ai.llm.Models
import de.unistuttgart.iste.meitrex.ai.llm.Usage
import de.unistuttgart.iste.meitrex.ai.search.Embeddings
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.toSqlTextArray
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.UUID

/** Catches up on what was skipped, and deletes what is old. */
@Component
class Maintenance(
    private val jdbc: JdbcClient,
    private val queue: JobQueue,
    private val models: Models,
    private val features: AiFeatures,
    private val sources: SourceStore,
    private val embeddings: Embeddings,
    private val courses: SourceCourses,
    private val files: AiFiles,
    private val docproc: DocprocClient,
    private val settings: SettingsService,
    private val usage: Usage,
    private val properties: AiProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    fun catchUpRegularly() {
        if (properties.background) catchUp()
    }

    /**
     * Files are processed again when something they had to do without is there now: a model, a setting of their course, or docproc.
     * If that fails for good they are left alone until somebody uploads or retries.
     */
    fun catchUp() {
        if (!docproc.enabled) return
        val ids = jdbc.sql(
            """select id from ai.source s where kind = 'MEDIA_RECORD' and (extract_again or cardinality(warnings) > 0)
                   and not exists (select 1 from ai.job where kind = 'MEDIA' and subject_id = s.id and state <> 'DONE')""",
        ).query(UUID::class.java).list().filterNotNull()
        sources.sources(ids).values.forEach { source ->
            val force = source.lacks(Warnings.IMAGES_SKIPPED, Warnings.IMAGES_OFF) && models.isAvailable(ModelRole.VISION) && features.anyModel(source.courseIds) ||
                source.lacks(Warnings.TRANSCRIPTION_SKIPPED, Warnings.TRANSCRIPTION_OFF) && models.isAvailable(ModelRole.TRANSCRIPTION) && features.transcription(source.courseIds)
            val enrich = source.lacks(Warnings.ENRICHMENT_SKIPPED, Warnings.ENRICHMENT_OFF) && models.isAvailable(ModelRole.UTILITY) && features.enrichment(source.courseIds)
            if (force || enrich || source.extractAgain) queue.enqueue(JobKind.MEDIA, source.id, if (force) mapOf("force" to true) else emptyMap(), priority = 40)
        }
    }

    private fun Source.lacks(vararg reasons: String) = reasons.any { it in warnings }

    @Scheduled(fixedDelayString = "PT10S")
    fun deleteFilesRegularly() {
        if (properties.background) deleteFiles()
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT2M")
    fun forgetUsersRegularly() {
        if (properties.background) usage.forgetUsers()
    }

    /** Files that could not be deleted stay in the list for the next time. */
    fun deleteFiles() {
        do {
            val keys = jdbc.sql("select object_key from ai.disposal order by at limit 1000").query(String::class.java).list().filterNotNull()
            if (keys.isEmpty()) return
            try {
                files.deleteAll(keys)
            } catch (e: Exception) {
                return log.warn("Could not delete {} files: {}", keys.size, e.message)
            }
            jdbc.sql("delete from ai.disposal where object_key = any(:keys::text[])").param("keys", keys.toSqlTextArray()).update()
        } while (keys.size == 1000)
    }

    @Scheduled(cron = "0 20 3 * * *")
    fun cleanUp() {
        if (!properties.background) return
        deleteExpired()
        courses.refresh(jdbc.sql("select id from ai.source where kind = 'MEDIA_RECORD'").query(UUID::class.java).list().filterNotNull())
        embeddings.deleteWithoutConsent()
        deleteUnusedCode()
    }

    fun deleteExpired() {
        val days = settings.get(AiSettings.RETENTION_DAYS)
        if (days > 0) {
            jdbc.sql("delete from ai.chat where updated_at < now() - :days * interval '1 day'").param("days", days).update()
            jdbc.sql("delete from ai.proactive_feedback where created_at < now() - :days * interval '1 day'").param("days", days).update()
        }
        // a document that failed shows its error until it is processed again; nobody asks for a feedback that failed
        jdbc.sql("delete from ai.job where (state = 'DONE' or state = 'FAILED' and kind = 'PROACTIVE_FEEDBACK') and finished_at < now() - interval '7 days'").update()
        // numbers without persons; the limits only need one day
        jdbc.sql("delete from ai.usage where at < now() - :days * interval '1 day'").param("days", settings.get(AiSettings.USAGE_RETENTION_DAYS)).update()
    }

    /** Of courses in which the tutor may no longer read it. */
    fun deleteUnusedCode() {
        val withoutTutor = jdbc.sql("select distinct course_id from ai.student_code").query(UUID::class.java).list().filterNotNull().filterNot { features.mayReadCode(it) }
        jdbc.sql("delete from ai.student_code where course_id = any(:courses::uuid[])").param("courses", withoutTutor.toSqlArray()).update()
    }
}
