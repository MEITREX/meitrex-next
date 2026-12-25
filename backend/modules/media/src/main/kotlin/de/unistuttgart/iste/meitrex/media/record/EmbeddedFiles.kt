package de.unistuttgart.iste.meitrex.media.record

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.time.OffsetDateTime
import java.util.UUID

/** Which files the texts of an assessment show, such as a picture in a question. Whoever may work on it has to see them. */
@Component
class EmbeddedFiles(private val jdbc: JdbcClient) {
    /** Replaces what is known, unless that is newer: events may arrive late and in another order. */
    fun set(contentId: UUID, recordIds: Collection<UUID>, asOf: OffsetDateTime) {
        jdbc.sql(
            """insert into media.embedded_files (content_id, media_record_ids, as_of) values (:content, :records::uuid[], :asOf)
               on conflict (content_id) do update set media_record_ids = excluded.media_record_ids, as_of = excluded.as_of
               where embedded_files.as_of < excluded.as_of""",
        ).param("content", contentId).param("records", recordIds.toArrayText()).param("asOf", asOf).update()
    }

    fun forget(contentIds: Collection<UUID>) {
        jdbc.sql("delete from media.embedded_files where content_id = any(?::uuid[])").param(contentIds.toArrayText()).update()
    }

    /** The contents that show each record. Records without one are missing. */
    fun contentsShowing(recordIds: Collection<UUID>): Map<UUID, List<UUID>> {
        if (recordIds.isEmpty()) return emptyMap()
        return jdbc.sql(
            """select shown.id, content_id from media.embedded_files, unnest(media_record_ids) as shown (id)
               where media_record_ids && :ids::uuid[] and shown.id = any(:ids::uuid[])""",
        ).param("ids", recordIds.toArrayText())
            .query { row, _ -> row.getObject(1, UUID::class.java) to row.getObject(2, UUID::class.java) }.list()
            .groupBy({ it.first }, { it.second })
    }

    private fun Collection<UUID>.toArrayText() = joinToString(",", "{", "}")
}
