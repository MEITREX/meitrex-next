package de.unistuttgart.iste.meitrex.media.upload

import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage
import de.unistuttgart.iste.meitrex.platform.storage.StoredObject
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.sql.ResultSet
import java.sql.Types
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

enum class UploadKind { MEDIA_RECORD, SUBMISSION_FILE }

sealed interface UploadResult {
    /** Nobody waits for the file any more. */
    data object Gone : UploadResult
    data object Missing : UploadResult

    /** Accepted before. */
    data object Unchanged : UploadResult
    data object Accepted : UploadResult

    /** Something else arrived at an address whose file has been accepted already. It was discarded. */
    data object AddressUsed : UploadResult
    data class Rejected(val problem: InvalidInputException) : UploadResult
}

/** The part of the module that owns files of one [kind]. All functions run in a transaction, those after [lock] in the same one. */
interface UploadReceiver {
    val kind: UploadKind
    val bucket: String

    /** Locks the row of the file, and before it whatever decides whether the file may still change. False if it is gone. */
    fun lock(fileId: UUID): Boolean

    /** [start]: the first bytes, see [SIGNATURE_LENGTH]. */
    fun problemWith(fileId: UUID, upload: StoredObject, start: ByteArray): InvalidInputException?

    /** Takes over the object at [objectKey]. False if the current file is the same, so that the object is not needed. */
    fun accept(fileId: UUID, objectKey: String, upload: StoredObject): Boolean

    /** [notifyOwner]: nobody waits for the answer, so tell the owner. */
    fun reject(fileId: UUID, problem: InvalidInputException, notifyOwner: Boolean)

    /** No file came within a day. */
    fun giveUp(fileId: UUID)
}

/** [etag]: the version that was accepted, null while the upload is awaited. */
data class PendingUpload(val objectKey: String, val fileId: UUID, val kind: UploadKind, val startedAt: OffsetDateTime, val etag: String?)

/**
 * Upload addresses we have handed out and whose files we look for. Each file has at most one that is still awaited.
 * Those already used, or whose file has been deleted, stay for a day: whatever arrives there late has to be removed.
 */
@Component
class PendingUploads(private val jdbc: JdbcClient) {
    /**
     * To be called whenever an upload address is given to a browser. Returns the key to upload the file to; for a file that
     * is awaited already, it is the same one. [ownerId]: who is subject to a limit, see [recentOf].
     */
    fun expect(kind: UploadKind, fileId: UUID, ownerId: UUID? = null): String = jdbc.sql(
        """insert into media.pending_upload (object_key, file_id, kind, owner_id, started_at, next_check_at)
           values (:key, :id, :kind, :owner, now(), now() + interval '15 seconds')
           on conflict (file_id) where etag is null do update set started_at = now(), next_check_at = excluded.next_check_at, attempts = 0
           returning object_key""",
    ).param("kind", kind.name).param("id", fileId).param("owner", ownerId, Types.OTHER).param("key", "$UPLOAD_AREA$fileId/${UUID.randomUUID()}")
        .query(String::class.java).single()

    /** How many addresses of this owner may still be used, those of deleted files included. */
    fun recentOf(ownerId: UUID): Int =
        jdbc.sql("select count(*) from media.pending_upload where owner_id = ? and started_at > now() - make_interval(secs => ?)")
            .params(ownerId, UPLOAD_VALIDITY.toSeconds().toDouble()).query(Int::class.java).single()

    /** The rows stay for as long as their addresses have to be watched. */
    fun forgetOwner(ownerId: UUID, ofFiles: Collection<UUID>? = null) {
        jdbc.sql("update media.pending_upload set owner_id = null where owner_id = :owner and (cast(:files as uuid[]) is null or file_id = any(:files::uuid[]))")
            .param("owner", ownerId).param("files", ofFiles?.toSqlArray()).update()
    }

    fun find(objectKey: String): PendingUpload? =
        jdbc.sql("select * from media.pending_upload where object_key = ?").param(objectKey).query(::toUpload).optional().orElse(null)

    /** The awaited one comes last. */
    fun ofFiles(fileIds: Collection<UUID>): List<PendingUpload> =
        jdbc.sql("select * from media.pending_upload where file_id = any(:ids::uuid[]) order by etag is null, started_at")
            .param("ids", fileIds.toSqlArray()).query(::toUpload).list()

    /** Due uploads, already moved to their next, later check: other replicas skip them, and so do we if this one fails. */
    fun claimDue(limit: Int): List<PendingUpload> = jdbc.sql(
        """update media.pending_upload set attempts = attempts + 1,
               next_check_at = now() + least(interval '1 hour', interval '15 seconds' * power(2, least(attempts, 10)))
           where object_key in (select object_key from media.pending_upload where next_check_at <= now()
                             order by next_check_at limit :limit for update skip locked)
           returning *""",
    ).param("limit", limit).query(::toUpload).list()

    /** Belongs into the transaction that takes the file over. The address stays watched for a while from now. */
    fun markReceived(objectKey: String, etag: String) {
        jdbc.sql("update media.pending_upload set etag = ?, started_at = now() where object_key = ?").params(etag, objectKey).update()
    }

    /** The file was rejected, so the user may try again with the same address. */
    fun restart(objectKey: String) {
        jdbc.sql("update media.pending_upload set started_at = now(), next_check_at = now() + interval '15 seconds', attempts = 0 where object_key = ?")
            .param(objectKey).update()
    }

    fun forget(objectKey: String) {
        jdbc.sql("delete from media.pending_upload where object_key = ?").param(objectKey).update()
    }

    private fun toUpload(row: ResultSet, @Suppress("unused") index: Int) = PendingUpload(
        row.getString("object_key"), row.getObject("file_id", UUID::class.java), UploadKind.valueOf(row.getString("kind")),
        row.getObject("started_at", OffsetDateTime::class.java), row.getString("etag"),
    )
}

private const val UPLOAD_AREA = "uploads/"

/** For ids and object keys, which need no quoting. */
private fun Collection<Any>.toSqlArray() = joinToString(",", "{", "}")

/**
 * Notices finished uploads: at once if the browser reports them, otherwise by looking into the store. Works with any S3 store.
 *
 * Browsers only ever get addresses in the upload area. An accepted upload is copied to a key of its own, to which nobody
 * has an address, so a file cannot change once it has been checked.
 */
@Component
class Uploads(
    private val pending: PendingUploads,
    private val storage: ObjectStorage,
    private val disposal: Disposal,
    private val transaction: TransactionTemplate,
    receivers: List<UploadReceiver>,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val receivers = receivers.associateBy { it.kind }

    /** The caller has checked that the user may upload this file. Not to be called in a transaction: copying can take a while. */
    fun confirm(kind: UploadKind, fileId: UUID) {
        val uploads = pending.ofFiles(listOf(fileId)).filter { it.kind == kind }
        val results = uploads.map { receive(it, notifyOwner = false) }
        results.firstNotNullOfOrNull { it as? UploadResult.Rejected }?.let { throw it.problem }
        if (UploadResult.Accepted in results) return
        if (UploadResult.AddressUsed in results) {
            throw InvalidInputException("This upload address has been used already. Ask for a new one.", "UPLOAD_ADDRESS_USED")
        }
        if (UploadResult.Gone in results) throw MeitrexNotFoundException("File", fileId)
        // the job may have been faster, and a new address may have been handed out since
        val recently = OffsetDateTime.now().minusMinutes(30)
        val known = uploads.zip(results).any { (upload, result) ->
            result == UploadResult.Unchanged && (upload.etag == null || upload.startedAt > recently || uploads.none { it.etag == null })
        }
        if (!known) throw InvalidInputException("The file has not been uploaded yet.", "UPLOAD_NOT_FOUND")
    }

    @Scheduled(
        fixedDelayString = "\${meitrex.media.upload-check-interval:PT10S}",
        initialDelayString = "\${meitrex.media.upload-check-interval:PT10S}",
    )
    fun checkPending() = pending.claimDue(100).forEach { upload ->
        try {
            check(upload)
        } catch (e: RuntimeException) {
            log.warn("Could not check the upload of {} {}: {}", upload.kind, upload.fileId, e.message)
        }
    }

    private fun check(upload: PendingUpload) {
        val result = receive(upload, notifyOwner = true)
        // these have restarted the clock
        if (result == UploadResult.Accepted || result is UploadResult.Rejected) return
        // until then, also used addresses are watched: whatever arrives there late has to be deleted
        if (Duration.between(upload.startedAt, OffsetDateTime.now()) < PATIENCE) return
        if (upload.etag == null) transaction.executeWithoutResult { receivers.getValue(upload.kind).giveUp(upload.fileId) }
        pending.forget(upload.objectKey)
    }

    /** Takes over a finished upload, exactly once however many calls run at the same time. */
    private fun receive(upload: PendingUpload, notifyOwner: Boolean): UploadResult {
        val receiver = receivers.getValue(upload.kind)
        val bucket = receiver.bucket
        repeat(ATTEMPTS) {
            val stored = storage.stat(bucket, upload.objectKey)
            // read after looking into the store: if another call has just taken the object away, this shows it
            val acceptedEtag = (pending.find(upload.objectKey) ?: return UploadResult.Gone).etag
            if (acceptedEtag != null) {
                if (stored == null) return UploadResult.Unchanged
                deleteQuietly(bucket, upload.objectKey)
                return if (stored.etag == acceptedEtag) UploadResult.Unchanged else UploadResult.AddressUsed
            }
            if (stored == null) return UploadResult.Missing
            val start = storage.firstBytes(bucket, upload.objectKey, SIGNATURE_LENGTH) ?: return@repeat
            refuse(receiver, upload, stored, start, notifyOwner)?.let { return it }

            val fileKey = "${upload.fileId}/${UUID.randomUUID()}"
            disposal.dispose(bucket, listOf(fileKey), after = Duration.ofHours(1)) // unless somebody owns it by then
            if (!storage.copy(bucket, upload.objectKey, fileKey, ifMatch = stored.etag)) return@repeat
            val copy = storage.stat(bucket, fileKey)
            if (copy?.size == stored.size && copy.contentType == stored.contentType) {
                val result = takeOver(receiver, upload, stored, start, fileKey, notifyOwner)
                deleteQuietly(bucket, upload.objectKey)
                if (result != UploadResult.Accepted) deleteQuietly(bucket, fileKey)
                return result
            }
            // the same bytes were uploaded again, but as another type
            deleteQuietly(bucket, fileKey)
        }
        return UploadResult.Missing // it keeps changing; the job looks again
    }

    /** Null if the file is fine. */
    private fun refuse(receiver: UploadReceiver, upload: PendingUpload, stored: StoredObject, start: ByteArray, notifyOwner: Boolean): UploadResult? {
        val refused = transaction.execute {
            if (!receiver.lock(upload.fileId)) return@execute UploadResult.Gone
            val problem = receiver.problemWith(upload.fileId, stored, start) ?: return@execute null
            if (pending.find(upload.objectKey)?.etag != null) return@execute UploadResult.AddressUsed // accepted in the meantime
            reject(receiver, upload, problem, notifyOwner)
        }
        if (refused != null) deleteQuietly(receiver.bucket, upload.objectKey)
        return refused
    }

    private fun reject(receiver: UploadReceiver, upload: PendingUpload, problem: InvalidInputException, notifyOwner: Boolean): UploadResult {
        pending.restart(upload.objectKey)
        receiver.reject(upload.fileId, problem, notifyOwner)
        return UploadResult.Rejected(problem)
    }

    private fun takeOver(
        receiver: UploadReceiver, upload: PendingUpload, stored: StoredObject, start: ByteArray, fileKey: String, notifyOwner: Boolean,
    ): UploadResult = transaction.execute {
        if (!receiver.lock(upload.fileId)) return@execute UploadResult.Gone
        // read after locking, so that only the first of two calls takes the file over
        if (pending.find(upload.objectKey)?.etag != null) return@execute UploadResult.Unchanged
        // again, because the copy took a while: a hand-in may have been graded since
        receiver.problemWith(upload.fileId, stored, start)?.let { return@execute reject(receiver, upload, it, notifyOwner) }
        pending.markReceived(upload.objectKey, stored.etag)
        if (!receiver.accept(upload.fileId, fileKey, stored)) return@execute UploadResult.Unchanged
        disposal.keep(receiver.bucket, fileKey)
        UploadResult.Accepted
    }!!

    /** What stays behind is found by the next check, or by [Disposal]. */
    private fun deleteQuietly(bucket: String, key: String) = try {
        storage.delete(bucket, key)
    } catch (e: RuntimeException) {
        log.warn("Could not delete {}/{}: {}", bucket, key, e.message)
    }

    private companion object {
        const val ATTEMPTS = 3
        val PATIENCE: Duration = Duration.ofDays(1)
    }
}
