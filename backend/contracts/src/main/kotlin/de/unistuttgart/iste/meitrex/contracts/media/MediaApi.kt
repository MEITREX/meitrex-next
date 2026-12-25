package de.unistuttgart.iste.meitrex.contracts.media

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import java.net.URI
import java.time.Duration
import java.util.UUID

/** Implemented by the media module. Only [recordIdsOpenTo] checks permissions: with all others that is up to the caller. */
interface MediaApi {
    /** Result has the order of [ids]; missing records are left out. */
    fun mediaRecordsByIds(ids: List<UUID>): List<MediaRecord>

    fun mediaRecordsByContentIds(contentIds: List<UUID>): Map<UUID, List<MediaRecord>>

    fun mediaRecordsByCourseId(courseId: UUID): List<MediaRecord>

    /** Like [mediaRecordsByContentIds] but cheap: no presigned URLs. */
    fun mediaRecordIdsByContentIds(contentIds: List<UUID>): Map<UUID, List<UUID>>

    fun contentIdsByMediaRecordIds(mediaRecordIds: List<UUID>): Map<UUID, List<UUID>>

    /**
     * Those of [mediaRecordIds] whose file the user may open and is meant to find: not those that are only embedded in a text,
     * because the name of a picture may be the solution.
     */
    fun recordIdsOpenTo(user: LoggedInUser, mediaRecordIds: Collection<UUID>): Set<UUID>

    /** Null while no file has been uploaded. */
    fun fileInfo(mediaRecordId: UUID): MediaFileInfo?

    /** Download address for services inside the deployment. */
    fun internalDownloadUrl(mediaRecordId: UUID, validFor: Duration = Duration.ofHours(1)): URI

    /** Where a service inside the deployment stores the PDF made from an Office file; report it with [standardizedFileStored]. */
    fun standardizedUploadUrl(mediaRecordId: UUID, validFor: Duration = Duration.ofHours(1)): URI

    fun standardizedFileStored(mediaRecordId: UUID)
}

data class MediaFileInfo(val name: String, val contentType: String?, val size: Long, val etag: String)
