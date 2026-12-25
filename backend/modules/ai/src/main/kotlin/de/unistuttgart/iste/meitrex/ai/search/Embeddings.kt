package de.unistuttgart.iste.meitrex.ai.search

import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.ingestion.Job
import de.unistuttgart.iste.meitrex.ai.ingestion.JobFailure
import de.unistuttgart.iste.meitrex.ai.ingestion.JobHandler
import de.unistuttgart.iste.meitrex.ai.ingestion.JobKind
import de.unistuttgart.iste.meitrex.ai.ingestion.JobQueue
import de.unistuttgart.iste.meitrex.ai.llm.CallContext
import de.unistuttgart.iste.meitrex.ai.llm.LlmException
import de.unistuttgart.iste.meitrex.ai.llm.ModelGateway
import de.unistuttgart.iste.meitrex.ai.llm.ModelGateway.EmbeddingPurpose
import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import de.unistuttgart.iste.meitrex.ai.llm.Models
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt

/**
 * Vectors of one model in one length. Searches use the ACTIVE space; after a change of the model a BUILDING space is filled in
 * the background and then takes its place.
 */
data class EmbeddingSpace(val id: Int, val model: String, val dimensions: Int, val active: Boolean)

@Component
class Embeddings(
    private val jdbc: JdbcClient,
    private val gateway: ModelGateway,
    private val models: Models,
    private val queue: JobQueue,
    private val consent: ModelConsent,
    private val properties: AiProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val problem = AtomicReference<String>()

    /** Why the configured model cannot be used for a new index, if so. */
    val lastProblem: String? get() = problem.get()

    fun spaces(): List<EmbeddingSpace> = jdbc.sql("select id, model, dimensions, state from ai.embedding_space order by state").query { rs, _ ->
        EmbeddingSpace(rs.getInt("id"), rs.getString("model"), rs.getInt("dimensions"), rs.getString("state") == "ACTIVE")
    }.list()

    fun active(): EmbeddingSpace? = if (models.isAvailable(ModelRole.EMBEDDING)) spaces().find { it.active } else null

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT5S")
    fun reconcileRegularly() {
        if (properties.background) reconcile()
    }

    /** Makes the index follow the configured model and queues whatever has no vector yet. */
    fun reconcile() {
        val model = models.nameOf(ModelRole.EMBEDDING) ?: return
        val spaces = spaces()
        val active = spaces.find { it.active }
        val building = spaces.find { !it.active }
        fun EmbeddingSpace.fits() = this.model == model && (properties.embeddingDimensions ?: dimensions) == dimensions
        when {
            building != null && !building.fits() -> {
                jdbc.sql("delete from ai.embedding_space where id = :id").param("id", building.id).update()
                if (active?.fits() != true) build(model)
            }
            building == null && active?.fits() != true -> build(model)
            else -> problem.set(null)
        }
        spaces().filter { missing(it) > 0 || !it.active }.forEach { queue.enqueueUnlessWaiting(it) }
    }

    /**
     * Forgets the vectors of texts that models may no longer see. Searches do without them at once; they are deleted only at
     * night, so that switching AI off and on for a course does not cost all its vectors each time.
     */
    fun deleteWithoutConsent() {
        jdbc.sql("delete from ai.chunk_embedding e using ai.source s where s.id = e.source_id and not s.course_ids && :courses::uuid[]")
            .param("courses", consent.courses().toSqlArray()).update()
    }

    /** Builds the index again with the same model, for example because the gateway now sends its name to another provider. */
    fun rebuild() {
        val model = models.nameOf(ModelRole.EMBEDDING) ?: return
        jdbc.sql("delete from ai.embedding_space where state = 'BUILDING'").update()
        build(model)
        spaces().filter { !it.active }.forEach { queue.enqueueUnlessWaiting(it) }
    }

    private fun build(model: String) {
        val dimensions = try {
            gateway.embed(model, listOf(PROBE), EmbeddingPurpose.DOCUMENT, CONTEXT).single().size
        } catch (e: LlmException) {
            problem.set("${e.kind}: ${e.message.orEmpty().take(300)}")
            return
        }
        if (dimensions > MAX_DIMENSIONS) {
            problem.set("The model returns $dimensions dimensions. At most $MAX_DIMENSIONS fit into the index; set meitrex.ai.embedding-dimensions.")
            return
        }
        problem.set(null)
        jdbc.sql("insert into ai.embedding_space (model, dimensions, state) values (:model, :dimensions, 'BUILDING') on conflict do nothing")
            .param("model", model).param("dimensions", dimensions).update()
        log.info("Building a search index with model {} ({} dimensions)", model, dimensions)
    }

    private fun JobQueue.enqueueUnlessWaiting(space: EmbeddingSpace) {
        val subject = subjectOf(space)
        val waiting = jdbc.sql("select exists(select 1 from ai.job where kind = 'REEMBED' and subject_id = :id and state in ('QUEUED', 'RUNNING'))")
            .param("id", subject).query(Boolean::class.java).single()
        if (!waiting) enqueue(JobKind.REEMBED, subject, mapOf("space" to space.id))
    }

    private fun subjectOf(space: EmbeddingSpace) = UUID(0, space.id.toLong())

    /** Tries at once; if that fails, a job does it later. Until then full text search finds the source. */
    fun embedOrQueue(sourceId: UUID) {
        if (!models.isAvailable(ModelRole.EMBEDDING)) return
        spaces().forEach { space ->
            try {
                @Suppress("ControlFlowWithEmptyBody")
                while (embedBatch(space, sourceId) { it() }) { }
            } catch (e: LlmException) {
                log.warn("Vectors of source {} are postponed: {}", sourceId, e.kind)
                queue.enqueueUnlessWaiting(space)
            }
        }
    }

    /** Fills [space] and makes it the active one when nothing is missing. */
    internal fun fill(job: Job) {
        val id = job.payload.path("space").asInt()
        val space = spaces().find { it.id == id } ?: return
        if (!models.isAvailable(ModelRole.EMBEDDING)) return
        @Suppress("ControlFlowWithEmptyBody")
        while (embedBatch(space, null) { queue.write(job, "EMBED", it) }) { }
        if (space.active) return
        queue.write(job, "SWITCH") {
            // the build may have been started over
            if (spaces().none { it.id == space.id }) return@write
            if (missing(space) > 0) throw JobFailure("CHUNKS_ADDED", "New text arrived", retryable = true, counts = false)
            jdbc.sql("delete from ai.embedding_space where state = 'ACTIVE'").update()
            jdbc.sql("update ai.embedding_space set state = 'ACTIVE' where id = :id").param("id", space.id).update()
        }
        log.info("The search index now uses model {}", space.model)
    }

    /** Between 0 and 1 while a new index is built. */
    fun progress(): Double? {
        val space = spaces().find { !it.active } ?: return null
        val chunks = jdbc.sql("select count(*) from ai.chunk c join ai.source s on s.id = c.source_id where s.course_ids && :courses::uuid[]")
            .param("courses", consent.courses().toSqlArray()).query(Long::class.java).single()
        return if (chunks == 0L) 1.0 else 1.0 - missing(space).toDouble() / chunks
    }

    private fun missing(space: EmbeddingSpace): Long = jdbc.sql("select count(*) from ai.chunk c where $MISSING")
        .param("space", space.id).param("courses", consent.courses().toSqlArray()).query(Long::class.java).single()

    private class Chunk(val id: Long, val sourceId: UUID, val text: String)

    /** False if there was nothing to do, also because the space or the source has gone. */
    private fun embedBatch(space: EmbeddingSpace, sourceId: UUID?, write: (() -> Unit) -> Unit): Boolean {
        val chunks = jdbc.sql("select id, source_id, text from ai.chunk c where (:source::uuid is null or source_id = :source::uuid) and $MISSING order by id limit $BATCH")
            .param("source", sourceId).param("space", space.id).param("courses", consent.courses().toSqlArray())
            .query { rs, _ -> Chunk(rs.getLong("id"), rs.getObject("source_id", UUID::class.java), rs.getString("text")) }.list()
        if (chunks.isEmpty()) return false
        val vectors = embedAll(space, chunks)
        write {
            chunks.zip(vectors).forEach { (chunk, vector) ->
                // the chunk or the space may be gone by now
                jdbc.sql(
                    """insert into ai.chunk_embedding (space_id, chunk_id, source_id, embedding, refused, refused_at)
                       select s.id, c.id, c.source_id, :vector::halfvec, :refused, case when :refused > 0 then now() end
                       from ai.embedding_space s, ai.chunk c where s.id = :space and c.id = :chunk
                       on conflict (space_id, chunk_id) do update set
                           embedding = excluded.embedding, refused = ai.chunk_embedding.refused + excluded.refused, refused_at = excluded.refused_at""",
                ).param("vector", vector?.toSqlVector()).param("refused", if (vector == null) 1 else 0).param("space", space.id).param("chunk", chunk.id).update()
            }
        }
        return true
    }

    /**
     * One text a provider refuses must not keep the others out of the index: it gets null and is tried again after some days.
     * But a gateway may also refuse everything for a while, so a refusal only counts if a harmless text is accepted right after it.
     */
    private fun embedAll(space: EmbeddingSpace, chunks: List<Chunk>): List<FloatArray?> = try {
        gateway.embed(space.model, chunks.map { it.text }, EmbeddingPurpose.DOCUMENT, CONTEXT).onEach { it.requireLength(space) }
    } catch (e: LlmException) {
        when {
            e.kind != LlmException.Kind.REJECTED && e.kind != LlmException.Kind.CONTEXT_TOO_LONG -> throw e
            chunks.size > 1 -> chunks.chunked((chunks.size + 1) / 2).flatMap { embedAll(space, it) }
            else -> {
                try {
                    gateway.embed(space.model, listOf(PROBE), EmbeddingPurpose.DOCUMENT, CONTEXT)
                } catch (probe: LlmException) {
                    throw LlmException(LlmException.Kind.UNAVAILABLE, "The gateway refuses every text: ${probe.message}", probe.retryAfter, probe)
                }
                log.warn("The embedding model refuses chunk {}; only full text search finds it", chunks.single().id)
                listOf(null)
            }
        }
    }

    /** Null if the question cannot be compared by meaning right now. */
    fun queryVector(space: EmbeddingSpace, text: String, context: CallContext): String? = try {
        gateway.embed(space.model, listOf(text), EmbeddingPurpose.QUERY, context, properties.timeouts.search).single().also { it.requireLength(space) }.toSqlVector()
    } catch (e: LlmException) {
        log.warn("Searching without vectors: {}", e.kind)
        null
    }

    private fun FloatArray.requireLength(space: EmbeddingSpace) {
        if (size != space.dimensions) {
            throw LlmException(LlmException.Kind.MISCONFIGURED, "Model ${space.model} now returns $size instead of ${space.dimensions} dimensions; build the index again")
        }
    }

    private fun FloatArray.toSqlVector(): String {
        val length = sqrt(fold(0.0) { sum, x -> sum + x * x }).toFloat()
        return joinToString(",", "[", "]") { (if (length > 0) it / length else 0f).toString() }
    }

    private companion object {
        const val BATCH = 32

        /** A vector must fit into one database page together with its row. */
        const val MAX_DIMENSIONS = 4000
        val CONTEXT = CallContext("index")
        const val PROBE = "probe"

        /** Chunks of courses with AI that have no vector yet. A refused text is tried five times, at growing intervals. */
        const val MISSING = """exists (select 1 from ai.source s where s.id = c.source_id and s.course_ids && :courses::uuid[])
            and exists (select 1 from ai.embedding_space where id = :space)
            and not exists (select 1 from ai.chunk_embedding e where e.space_id = :space and e.chunk_id = c.id
                            and (e.embedding is not null or e.refused >= 5 or e.refused_at > now() - e.refused * interval '1 day'))"""
    }
}

@Component
class EmbeddingJob(private val embeddings: Embeddings) : JobHandler {
    override val kind = JobKind.REEMBED
    override fun run(job: Job) = embeddings.fill(job)
}
