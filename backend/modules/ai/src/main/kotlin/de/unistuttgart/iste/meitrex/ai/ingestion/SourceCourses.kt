package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import org.springframework.stereotype.Component
import java.util.UUID

/** The courses of a file: its own and those of the contents that show it. Their settings decide what may happen to it. */
@Component
class SourceCourses(private val media: MediaApi, private val contents: ContentApi, private val sources: SourceStore) {
    fun of(record: MediaRecord): List<UUID> = of(listOf(record)).getValue(record.id)

    private fun of(records: List<MediaRecord>): Map<UUID, List<UUID>> {
        val contentIds = records.flatMap { it.contentIds }.distinct()
        val courseOfContent = if (contentIds.isEmpty()) emptyMap() else contents.contentsByIds(contentIds).associate { it.id to it.metadata.courseId }
        return records.associate { record -> record.id to (record.courseIds + record.contentIds.mapNotNull { courseOfContent[it] }).distinct() }
    }

    /** There is no event when a file moves to another course. */
    fun refresh(recordIds: Collection<UUID>) = recordIds.chunked(100).forEach { ids ->
        of(media.mediaRecordsByIds(ids)).forEach { (id, courses) -> sources.setCourses(id, courses) }
    }
}
