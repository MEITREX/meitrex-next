package de.unistuttgart.iste.meitrex.ai.search

import de.unistuttgart.iste.meitrex.ai.ingestion.SourceKind
import de.unistuttgart.iste.meitrex.ai.llm.CallContext
import de.unistuttgart.iste.meitrex.ai.llm.LlmException
import de.unistuttgart.iste.meitrex.ai.llm.ModelGateway
import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import de.unistuttgart.iste.meitrex.ai.llm.Models
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.uuid
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.UUID

/** [distance] is 0 for the best possible hit and 1 for the worst: the user interface sorts it in ascending order. */
class Hit(val segmentId: UUID, val sourceId: UUID, val kind: SourceKind, val excerpt: String, val distance: Double)

/** Full text and vector search, merged by reciprocal rank. Either half may fail or be missing. */
@Component
class HybridSearch(
    jdbcTemplate: JdbcTemplate,
    private val embeddings: Embeddings,
    private val models: Models,
    private val gateway: ModelGateway,
    private val consent: ModelConsent,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val jdbc = JdbcClient.create(JdbcTemplate(jdbcTemplate.dataSource!!).apply { queryTimeout = 3 })

    private class Found(val segmentId: UUID, val sourceId: UUID, val kind: SourceKind, val text: String)

    val usesModels get() = embeddings.active() != null || models.isAvailable(ModelRole.RERANK)

    /**
     * Searches in [sourceIds] only. They must come from [AccessibleSources]. Models see the question only if one of the sources
     * belongs to a course with AI, and never see text of the others.
     */
    fun search(query: String, sourceIds: Collection<UUID>, limit: Int, context: CallContext, mayUseModels: Boolean = true): List<Hit> {
        val question = query.replace("\u0000", "").trim().take(2000)
        if (question.isEmpty() || sourceIds.isEmpty()) return emptyList()
        val shareable = if (mayUseModels && usesModels) consent.filter(sourceIds) else emptySet()
        val arms = listOf(attempt("full text") { lexical(question, sourceIds) }, attempt("vector") { dense(question, shareable, context) })
        val scores = mutableMapOf<UUID, Double>()
        val best = mutableMapOf<UUID, Found>()
        arms.forEach { arm ->
            arm.distinctBy { it.segmentId }.forEachIndexed { rank, found ->
                scores.merge(found.segmentId, 1.0 / (RRF_K + rank + 1), Double::plus)
                best.putIfAbsent(found.segmentId, found)
            }
        }
        val fused = best.values.sortedByDescending { scores.getValue(it.segmentId) }
        val reranked = rerank(question, fused, shareable, context)
        return if (reranked != null) {
            reranked.take(limit).mapIndexed { rank, found -> found.toHit(rank.toDouble() / reranked.size) }
        } else {
            fused.take(limit).map { it.toHit(1 - scores.getValue(it.segmentId) / (arms.size.toDouble() / (RRF_K + 1))) }
        }
    }

    private fun Found.toHit(distance: Double) = Hit(segmentId, sourceId, kind, text, distance)

    /** Segments with a similar meaning as one of the source [origin], by cosine distance; nothing without an embedding model. */
    fun similarTo(segmentId: UUID, origin: UUID, sourceIds: Collection<UUID>, limit: Int): List<Hit> {
        val space = embeddings.active() ?: return emptyList()
        return jdbc.sql(
            """with origin as (select e.embedding from ai.chunk_embedding e join ai.chunk c on c.id = e.chunk_id
                               where e.space_id = :space and c.segment_id = :segment and e.source_id = any(:shareable::uuid[])
                                 and e.embedding is not null order by c.position limit 1)
               select g.id, g.source_id, s.kind, min(c.text) as text, min(e.embedding <=> o.embedding) as distance
               from origin o, ai.chunk_embedding e
               join ai.chunk c on c.id = e.chunk_id join ai.segment g on g.id = c.segment_id
               join ai.source s on s.id = g.source_id and s.generation = g.generation
               where e.space_id = :space and e.source_id = any(:sources::uuid[]) and e.source_id = any(:shareable::uuid[]) and g.id <> :segment and (e.embedding <=> o.embedding) <> 'NaN'
               group by g.id, g.source_id, s.kind order by distance limit :limit""",
        ).param("space", space.id).param("segment", segmentId).param("sources", sourceIds.toSqlArray()).param("limit", limit)
            .param("shareable", consent.filter(sourceIds + origin).toSqlArray())
            .query { rs, _ -> Hit(rs.uuid("id"), rs.uuid("source_id"), SourceKind.valueOf(rs.getString("kind")), rs.getString("text"), rs.getDouble("distance")) }.list()
    }

    /** Whole words first, then compounds that begin or end with one of the words, such as Suchbaum for Baum. */
    private fun lexical(question: String, sourceIds: Collection<UUID>): List<Found> = jdbc.sql(
        """select g.id, g.source_id, s.kind, c.text from ai.search_query(:question) q, ai.compound_pattern(:question) p, ai.chunk c
           join ai.segment g on g.id = c.segment_id join ai.source s on s.id = g.source_id and s.generation = g.generation
           where c.source_id = any(:sources::uuid[]) and (c.tsv @@ q or ai.fold(c.text) ~ p)
           order by coalesce(ts_rank_cd(c.tsv, q, 1), 0) desc, c.id limit $ARM_LIMIT""",
    ).param("question", question).param("sources", sourceIds.toSqlArray()).query { rs, _ -> found(rs) }.list()

    private fun dense(question: String, sourceIds: Collection<UUID>, context: CallContext): List<Found> {
        if (sourceIds.isEmpty()) return emptyList()
        val space = embeddings.active() ?: return emptyList()
        val vector = embeddings.queryVector(space, question, context) ?: return emptyList()
        return jdbc.sql(
            """select g.id, g.source_id, s.kind, c.text from ai.chunk_embedding e
               join ai.chunk c on c.id = e.chunk_id join ai.segment g on g.id = c.segment_id
               join ai.source s on s.id = g.source_id and s.generation = g.generation
               where e.space_id = :space and e.source_id = any(:sources::uuid[]) and (e.embedding <=> :vector::halfvec) <> 'NaN'
               order by e.embedding <=> :vector::halfvec limit $ARM_LIMIT""",
        ).param("space", space.id).param("vector", vector).param("sources", sourceIds.toSqlArray()).query { rs, _ -> found(rs) }.list()
    }

    private fun found(rs: java.sql.ResultSet) = Found(rs.uuid("id"), rs.uuid("source_id"), SourceKind.valueOf(rs.getString("kind")), rs.getString("text"))

    private fun attempt(name: String, arm: () -> List<Found>): List<Found> = try {
        arm()
    } catch (e: DataAccessException) {
        log.warn("The {} half of a search failed: {}", name, e.javaClass.simpleName)
        emptyList()
    }

    /** Puts the [shareable] ones of the best hits into a better order. The others keep their places. */
    private fun rerank(question: String, found: List<Found>, shareable: Set<UUID>, context: CallContext): List<Found>? {
        val candidates = found.take(RERANK_LIMIT).filter { it.sourceId in shareable }
        if (candidates.size < 2 || !models.isAvailable(ModelRole.RERANK)) return null
        return try {
            val scores = gateway.rerank(question, candidates.map { it.text }, context)
            val ordered = candidates.withIndex().sortedByDescending { scores[it.index] }.map { it.value }.iterator()
            found.mapIndexed { index, hit -> if (index < RERANK_LIMIT && hit.sourceId in shareable) ordered.next() else hit }
        } catch (_: LlmException) {
            null
        }
    }

    private companion object {
        const val RRF_K = 60
        const val ARM_LIMIT = 50
        const val RERANK_LIMIT = 30
    }
}
