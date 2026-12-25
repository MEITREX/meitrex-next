package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaFileInfo
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.util.UUID

/** What other modules may do. The records they get have download addresses, but none for uploads and no progress. */
@Service
@Transactional(readOnly = true)
class MediaApiService(private val records: MediaRecordRepository, private val files: MediaFiles, private val service: MediaRecordService) : MediaApi {
    override fun mediaRecordsByIds(ids: List<UUID>): List<MediaRecord> {
        val found = records.findAllById(ids).associateBy { it.id }
        return ids.mapNotNull { found[it]?.withUrls() }
    }

    override fun mediaRecordsByContentIds(contentIds: List<UUID>): Map<UUID, List<MediaRecord>> {
        val found = records.findAllByContentIds(contentIds).map { it.withUrls() }
        return contentIds.associateWith { id -> found.filter { id in it.contentIds } }
    }

    override fun mediaRecordsByCourseId(courseId: UUID): List<MediaRecord> = records.findAllByCourseIds(listOf(courseId)).map { it.withUrls() }

    override fun mediaRecordIdsByContentIds(contentIds: List<UUID>): Map<UUID, List<UUID>> {
        val links = records.findLinksByContentIds(contentIds).groupBy({ it.contentId }, { it.mediaRecordId })
        return contentIds.associateWith { links[it].orEmpty() }
    }

    override fun contentIdsByMediaRecordIds(mediaRecordIds: List<UUID>): Map<UUID, List<UUID>> {
        val links = records.findLinksByMediaRecordIds(mediaRecordIds).groupBy({ it.mediaRecordId }, { it.contentId })
        return mediaRecordIds.associateWith { links[it].orEmpty() }
    }

    override fun recordIdsOpenTo(user: LoggedInUser, mediaRecordIds: Collection<UUID>): Set<UUID> =
        if (mediaRecordIds.isEmpty()) emptySet() else service.openable(records.findAllById(mediaRecordIds).map { it.toDto() }, user, orEmbedded = false).toSet()

    override fun fileInfo(mediaRecordId: UUID): MediaFileInfo? = records.findByIdOrNull(mediaRecordId)?.let { record ->
        record.file?.let { MediaFileInfo(record.name, it.contentType, it.size, it.etag) }
    }

    override fun internalDownloadUrl(mediaRecordId: UUID, validFor: Duration) = files.internalDownloadUrl(mediaRecordId, validFor)

    override fun standardizedUploadUrl(mediaRecordId: UUID, validFor: Duration) = files.internalPdfUploadUrl(mediaRecordId, validFor)

    /** Asks the store, so it must not hold a database connection. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    override fun standardizedFileStored(mediaRecordId: UUID) = files.pdfStored(mediaRecordId)

    private fun MediaRecordEntity.withUrls() = toDto().copy(downloadUrl = files.downloadUrl(this), standardizedDownloadUrl = files.pdfUrl(this))
}
