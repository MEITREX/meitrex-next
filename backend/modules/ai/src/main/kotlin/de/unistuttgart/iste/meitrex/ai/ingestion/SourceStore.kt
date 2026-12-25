package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.doubleOrNull
import de.unistuttgart.iste.meitrex.ai.intOrNull
import de.unistuttgart.iste.meitrex.ai.texts
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.toSqlTextArray
import de.unistuttgart.iste.meitrex.ai.uuid
import de.unistuttgart.iste.meitrex.ai.uuids
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.time.Duration
import java.util.UUID
import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage

enum class SourceKind { MEDIA_RECORD, ASSESSMENT }

class Source(
    val id: UUID, val kind: SourceKind, val name: String, val generation: Int, val objectVersion: String?, val pendingGeneration: Int?, val pendingVersion: String?,
    val mediaType: String?, val summary: List<String>, val tags: List<String>, val captions: String?, val warnings: List<String>, val language: String?,
    val extractAgain: Boolean, val courseIds: List<UUID>, val processedWith: String?,
)

class Segment(
    val id: UUID, val sourceId: UUID, val generation: Int, val position: Int, val startSeconds: Double?, val endSeconds: Double?,
    val title: String?, val body: String, val screenText: String, val thumbnailKey: String?, val imageKey: String?,
) {
    val isTimed get() = startSeconds != null

    /** Everything that can be read or heard in it. */
    val text get() = listOf(screenText, body).filter { it.isNotBlank() }.joinToString("\n")
}

/** Files that belong to processed documents, such as page previews. */
@Component
class AiFiles(private val storage: ObjectStorage) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val bucket by lazy { "ai-sources".also(storage::ensureBucket) }

    fun put(key: String, bytes: ByteArray, contentType: String) = storage.put(bucket, key, bytes.inputStream(), bytes.size.toLong(), contentType)
    fun read(key: String): ByteArray = storage.open(bucket, key).use { it.readBytes() }
    fun url(key: String): String = storage.downloadUrl(bucket, key, Duration.ofHours(6)).toString()

    fun deleteAll(keys: Collection<String>) = storage.deleteAll(bucket, keys)
}

@Component
class SourceStore(private val jdbc: JdbcClient) {
    fun source(id: UUID): Source? = sources(listOf(id))[id]

    fun sources(ids: Collection<UUID>): Map<UUID, Source> =
        jdbc.sql("select * from ai.source where id = any(:ids::uuid[])").param("ids", ids.toSqlArray()).query { rs, _ ->
            Source(
                rs.uuid("id"), SourceKind.valueOf(rs.getString("kind")), rs.getString("name"), rs.getInt("generation"), rs.getString("object_version"),
                rs.intOrNull("pending_generation"), rs.getString("pending_version"), rs.getString("media_type"), rs.texts("summary"), rs.texts("tags"),
                rs.getString("captions_vtt"), rs.texts("warnings"), rs.getString("language"), rs.getBoolean("extract_again"), rs.uuids("course_ids"), rs.getString("processed_with"),
            )
        }.list().associateBy { it.id }

    fun create(id: UUID, kind: SourceKind, name: String, mediaType: String?, courseIds: List<UUID>) {
        jdbc.sql(
            """insert into ai.source (id, kind, name, media_type, course_ids) values (:id, :kind, :name, :type, :courses::uuid[])
               on conflict (id) do update set name = excluded.name, media_type = excluded.media_type, course_ids = excluded.course_ids""",
        ).param("id", id).param("kind", kind.name).param("name", name).param("type", mediaType).param("courses", courseIds.toSqlArray()).update()
    }

    fun setCourses(id: UUID, courseIds: List<UUID>) {
        jdbc.sql("update ai.source set course_ids = :courses::uuid[] where id = :id").param("courses", courseIds.toSqlArray()).param("id", id).update()
    }

    /** The next run extracts the file even if it has not changed. */
    fun requestExtraction(id: UUID) {
        jdbc.sql("update ai.source set extract_again = true, pending_version = null where id = :id").param("id", id).update()
    }

    /**
     * Takes back what is visible if it comes from another file than [version]. The old file may have been uploaded by mistake,
     * so this must not wait until the new one is processed.
     */
    @Transactional
    fun hideUnless(id: UUID, version: String) {
        val source = source(id) ?: return
        if (source.objectVersion == null || source.objectVersion == version) return
        val keep = source.pendingGeneration?.takeIf { source.pendingVersion == version }
        jdbc.sql("update ai.source set generation = 0, object_version = null, summary = '{}', tags = '{}' where id = :id").param("id", id).update()
        if (keep == null) {
            jdbc.sql(
                """update ai.source set pending_generation = null, pending_version = null, page_count = null, duration_seconds = null, captions_vtt = null,
                       language = null, warnings = '{}' where id = :id""",
            ).param("id", id).update()
        }
        deleteOtherGenerations(id, keep ?: 0)
    }

    /** Removes what an interrupted run left of [generation]. */
    fun clearGeneration(id: UUID, generation: Int) {
        disposeFiles(id, "generation = :generation", generation)
        jdbc.sql("delete from ai.segment where source_id = :id and generation = :generation").param("id", id).param("generation", generation).update()
        jdbc.sql("delete from ai.audio_chunk where source_id = :id and generation = :generation").param("id", id).param("generation", generation).update()
    }

    fun setPending(id: UUID, generation: Int, version: String?, pageCount: Int?, durationSeconds: Double?, warnings: List<String>) {
        jdbc.sql(
            """update ai.source set pending_generation = :generation, pending_version = :version, extract_again = false, page_count = :pages, duration_seconds = :duration,
                   warnings = :warnings::text[], updated_at = now() where id = :id""",
        ).param("generation", generation).param("version", version).param("pages", pageCount).param("duration", durationSeconds)
            .param("warnings", warnings.toSqlTextArray()).param("id", id).update()
    }

    /** Shows [generation] to readers and deletes all others. */
    fun activate(id: UUID, generation: Int) {
        // summary, tags and captions described the old file
        jdbc.sql(
            """update ai.source set generation = :generation, object_version = pending_version, pending_generation = null, pending_version = null,
                   summary = '{}', tags = '{}', updated_at = now() where id = :id""",
        ).param("generation", generation).param("id", id).update()
        deleteOtherGenerations(id, generation)
    }

    private fun deleteOtherGenerations(id: UUID, generation: Int) {
        disposeFiles(id, "generation <> :generation", generation)
        jdbc.sql("delete from ai.segment where source_id = :id and generation <> :generation").param("id", id).param("generation", generation).update()
        jdbc.sql("delete from ai.audio_chunk where source_id = :id and generation <> :generation").param("id", id).param("generation", generation).update()
    }

    @Transactional
    fun delete(ids: Collection<UUID>) {
        ids.forEach { disposeFiles(it, "generation <> :generation", -1) }
        jdbc.sql("delete from ai.source where id = any(:ids::uuid[])").param("ids", ids.toSqlArray()).update()
        jdbc.sql("delete from ai.job where subject_id = any(:ids::uuid[]) and state <> 'RUNNING'").param("ids", ids.toSqlArray()).update()
        jdbc.sql("delete from ai.segment_link where content_id = any(:ids::uuid[])").param("ids", ids.toSqlArray()).update()
    }

    private fun disposeFiles(id: UUID, condition: String, generation: Int) {
        jdbc.sql(
            """insert into ai.disposal (object_key)
               select key from (select unnest(array[thumbnail_key, image_key]) as key from ai.segment where source_id = :id and $condition
                                union select object_key from ai.audio_chunk where source_id = :id and $condition) files
               where key is not null on conflict do nothing""",
        ).param("id", id).param("generation", generation).update()
    }

    fun addSegment(segment: Segment, features: ByteArray?) {
        jdbc.sql(
            """insert into ai.segment (id, source_id, generation, position, start_seconds, end_seconds, title, body, thumbnail_key, image_key, visual_features)
               values (:id, :source, :generation, :position, :start, :end, :title, :body, :thumbnail, :image, :features)""",
        ).param("id", segment.id).param("source", segment.sourceId).param("generation", segment.generation).param("position", segment.position)
            .param("start", segment.startSeconds).param("end", segment.endSeconds).param("title", segment.title).param("body", segment.body.withoutNul())
            .param("thumbnail", segment.thumbnailKey).param("image", segment.imageKey).param("features", features).update()
    }

    /** Segments of one generation in their order. */
    fun segments(sourceId: UUID, generation: Int): List<Segment> =
        jdbc.sql("select * from ai.segment where source_id = :source and generation = :generation order by position")
            .param("source", sourceId).param("generation", generation).query { rs, _ -> rs.toSegment() }.list()

    /** The visible segments of several sources. */
    fun visibleSegments(sourceIds: Collection<UUID>): Map<UUID, List<Segment>> = jdbc.sql(
        "select g.* from ai.segment g join ai.source s on s.id = g.source_id and s.generation = g.generation where s.id = any(:ids::uuid[]) order by g.position",
    ).param("ids", sourceIds.toSqlArray()).query { rs, _ -> rs.toSegment() }.list().groupBy { it.sourceId }

    fun visibleSegmentsByIds(ids: Collection<UUID>): Map<UUID, Segment> = jdbc.sql(
        "select g.* from ai.segment g join ai.source s on s.id = g.source_id and s.generation = g.generation where g.id = any(:ids::uuid[])",
    ).param("ids", ids.toSqlArray()).query { rs, _ -> rs.toSegment() }.list().associateBy { it.id }

    /** Body and screen text; they are cut into chunks again afterwards. */
    fun setText(segmentId: UUID, body: String, screenText: String) {
        jdbc.sql("update ai.segment set body = :body, screen_text = :screen, chunked = false where id = :id and (body, screen_text) is distinct from (:body, :screen)")
            .param("body", body.withoutNul()).param("screen", screenText.withoutNul()).param("id", segmentId).update()
    }

    fun setImageRead(segmentId: UUID) {
        jdbc.sql("insert into ai.disposal (object_key) select image_key from ai.segment where id = :id and image_key is not null on conflict do nothing").param("id", segmentId).update()
        jdbc.sql("update ai.segment set image_key = null where id = :id").param("id", segmentId).update()
    }

    fun setTitle(segmentId: UUID, title: String) {
        jdbc.sql("update ai.segment set title = :title where id = :id").param("title", title.take(200)).param("id", segmentId).update()
    }

    fun setWarnings(id: UUID, warnings: List<String>) {
        jdbc.sql("update ai.source set warnings = :warnings::text[] where id = :id").param("warnings", warnings.toSqlTextArray()).param("id", id).update()
    }

    /** [setup]: see [Retries.setup]. */
    fun setProcessedWith(id: UUID, setup: String) {
        jdbc.sql("update ai.source set processed_with = :setup where id = :id").param("setup", setup).param("id", id).update()
    }

    fun setSummary(id: UUID, summary: List<String>, tags: List<String>) {
        jdbc.sql("update ai.source set summary = :summary::text[], tags = :tags::text[], updated_at = now() where id = :id")
            .param("summary", summary.toSqlTextArray()).param("tags", tags.toSqlTextArray()).param("id", id).update()
    }

    fun setCaptions(id: UUID, captions: String?) {
        jdbc.sql("update ai.source set captions_vtt = :captions where id = :id").param("captions", captions).param("id", id).update()
    }

    fun setLanguage(id: UUID, language: String) {
        jdbc.sql("update ai.source set language = :language where id = :id").param("language", language).param("id", id).update()
    }

    /** Cuts the segments that have new text. */
    fun writeChunks(source: Source, generation: Int) {
        val pending = jdbc.sql("select * from ai.segment where source_id = :source and generation = :generation and not chunked order by position")
            .param("source", source.id).param("generation", generation).query { rs, _ -> rs.toSegment() }.list()
        pending.forEach { segment ->
            jdbc.sql("delete from ai.chunk where segment_id = :segment").param("segment", segment.id).update()
            val place = segment.title ?: if (segment.isTimed) segment.startSeconds!!.toClock() else "${segment.position + 1}"
            val label = if (source.kind == SourceKind.MEDIA_RECORD) "${source.name} · $place" else source.name
            Chunker.split(segment.text, label).forEachIndexed { index, text ->
                jdbc.sql("insert into ai.chunk (segment_id, source_id, position, text) values (:segment, :source, :position, :text)")
                    .param("segment", segment.id).param("source", source.id).param("position", index).param("text", text.trim()).update()
            }
            jdbc.sql("update ai.segment set chunked = true where id = :id").param("id", segment.id).update()
        }
    }

    private fun ResultSet.toSegment() = Segment(
        uuid("id"), uuid("source_id"), getInt("generation"), getInt("position"), doubleOrNull("start_seconds"), doubleOrNull("end_seconds"),
        getString("title"), getString("body"), getString("screen_text"), getString("thumbnail_key"), getString("image_key"),
    )

    /** Postgres refuses this character, and some PDFs contain it. */
    private fun String.withoutNul() = replace("\u0000", "")
}

internal fun Double.toClock(): String = toInt().let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
