package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.DocprocProperties
import de.unistuttgart.iste.meitrex.ai.search.Embeddings
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.uuid
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.Base64
import java.util.UUID

/** Makes the public text of an assessment searchable. The segment of a question or card has the id of its item, by which others ask for it. */
@Component
class AssessmentIngestion(
    private val queue: JobQueue,
    private val sources: SourceStore,
    private val embeddings: Embeddings,
    private val contents: ContentApi,
) : JobHandler {
    override val kind = JobKind.ASSESSMENT

    override fun run(job: Job) {
        val tasks = job.payload.path("tasks").properties().map { (id, text) -> UUID.fromString(id) to text.asString("") }.filter { it.second.isNotBlank() }
        val content = contents.contentsByIds(listOf(job.subjectId)).firstOrNull()
        if (content == null || tasks.isEmpty()) {
            sources.delete(listOf(job.subjectId))
            return
        }
        queue.write(job, "CHUNK") {
            sources.create(job.subjectId, SourceKind.ASSESSMENT, content.metadata.name, null, listOf(content.metadata.courseId))
            val current = sources.source(job.subjectId)!!.generation
            sources.clearGeneration(job.subjectId, current) // the ids are used again
            val generation = current + 1
            tasks.forEachIndexed { index, (id, text) ->
                sources.addSegment(Segment(id, job.subjectId, generation, index, null, null, null, text, "", null, null), null)
            }
            sources.setPending(job.subjectId, generation, null, null, null, emptyList())
            sources.writeChunks(sources.source(job.subjectId)!!, generation)
            sources.activate(job.subjectId, generation)
        }
        embeddings.embedOrQueue(job.subjectId)
    }
}

/** Finds the slides that are shown in the videos of the same content. */
@Component
class LinkIngestion(
    private val queue: JobQueue,
    private val docproc: DocprocClient,
    private val properties: DocprocProperties,
    private val media: MediaApi,
    private val courses: SourceCourses,
    private val jdbc: JdbcClient,
) : JobHandler {
    override val kind = JobKind.LINK

    private class Pictured(val id: UUID, val sourceId: UUID, val timed: Boolean, val features: ByteArray)

    override fun run(job: Job) {
        val contentId = job.subjectId
        val recordIds = media.mediaRecordIdsByContentIds(listOf(contentId))[contentId].orEmpty()
        courses.refresh(recordIds)
        queue.write(job, "CLEAR") {
            jdbc.sql(
                """delete from ai.segment_link l where content_id = :content and exists (
                       select 1 from ai.segment g where g.id in (l.segment1_id, l.segment2_id) and not g.source_id = any(:ids::uuid[]))""",
            ).param("content", contentId).param("ids", recordIds.toSqlArray()).update()
        }
        if (!docproc.enabled) return
        val (frames, pages) = jdbc.sql(
            """select g.id, g.source_id, g.start_seconds is not null as timed, g.visual_features
               from ai.segment g join ai.source s on s.id = g.source_id and s.generation = g.generation
               where s.id = any(:ids::uuid[]) and g.visual_features is not null""",
        ).param("ids", recordIds.toSqlArray()).query { rs, _ -> Pictured(rs.uuid("id"), rs.uuid("source_id"), rs.getBoolean("timed"), rs.getBytes("visual_features")) }
            .list().partition { it.timed }
        val links = mutableListOf<Triple<UUID, UUID, Int>>()
        if (frames.isNotEmpty() && pages.isNotEmpty()) {
            fun List<Pictured>.toRequest() = map { mapOf("id" to it.id.toString(), "features" to Base64.getEncoder().encodeToString(it.features)) }
            try {
                docproc.stream("/v1/matches", mapOf("left" to frames.toRequest(), "right" to pages.toRequest(), "minInliers" to properties.matchMinInliers)) { line ->
                    if (line.path("type").asString("") == "match") {
                        links += Triple(UUID.fromString(line.path("leftId").asString()), UUID.fromString(line.path("rightId").asString()), line.path("inliers").asInt())
                    }
                }
            } catch (e: DocprocException) {
                if (e.code != "FEATURES_OUTDATED") throw e
                recordIds.forEach { queue.enqueue(JobKind.MEDIA, it, mapOf("force" to true), priority = 40) } // these queue the links again
                return
            }
        }
        queue.write(job, "LINK") {
            jdbc.sql("delete from ai.segment_link where content_id = :content").param("content", contentId).update()
            links.forEach { (left, right, score) ->
                // a segment may have been replaced since
                jdbc.sql(
                    """insert into ai.segment_link (content_id, segment1_id, segment2_id, score)
                       select :content, a.id, b.id, :score from ai.segment a, ai.segment b where a.id = :left and b.id = :right on conflict do nothing""",
                ).param("content", contentId).param("left", left).param("right", right).param("score", score).update()
            }
        }
    }
}
