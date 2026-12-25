package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordDeletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordFileCreatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MediaType
import de.unistuttgart.iste.meitrex.media.upload.DOWNLOAD_VALIDITY
import de.unistuttgart.iste.meitrex.media.upload.Disposal
import de.unistuttgart.iste.meitrex.media.upload.MEDIA_BUCKET
import de.unistuttgart.iste.meitrex.media.upload.PendingUploads
import de.unistuttgart.iste.meitrex.media.upload.SIGNATURE_LENGTH
import de.unistuttgart.iste.meitrex.media.upload.UPLOAD_VALIDITY
import de.unistuttgart.iste.meitrex.media.upload.UploadKind
import de.unistuttgart.iste.meitrex.media.upload.UploadPolicy
import de.unistuttgart.iste.meitrex.media.upload.UploadReceiver
import de.unistuttgart.iste.meitrex.media.upload.UploadedFile
import de.unistuttgart.iste.meitrex.media.upload.looksLike
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage
import de.unistuttgart.iste.meitrex.platform.storage.StoredObject
import java.time.Duration
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.MediaTypeFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.util.InvalidMimeTypeException
import org.springframework.util.MimeType

private val EXTENSIONS = mapOf(
    "application/pdf" to "pdf",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
    "application/vnd.ms-powerpoint" to "ppt",
    "application/msword" to "doc",
    "application/zip" to "zip",
    "video/mp4" to "mp4",
    "video/webm" to "webm",
    "audio/mpeg" to "mp3",
    "image/png" to "png",
    "image/jpeg" to "jpg",
)

private const val PDF = "application/pdf"

/** What docproc makes from an Office file. Pictures can make it larger than the file itself. */
private const val MAX_PDF_SIZE = 2L shl 30

private val SHOWN_TYPES = setOf("application/pdf", "image/png", "image/jpeg", "image/gif", "image/webp", "image/avif", "image/bmp")

/**
 * The files of media records. Every version has a key of its own; the previous one is deleted once the new one is
 * accepted. If the original is an Office file, a PDF is stored next to it.
 */
@Service
class MediaFiles(
    private val records: MediaRecordRepository,
    private val storage: ObjectStorage,
    private val policy: UploadPolicy,
    private val pending: PendingUploads,
    private val disposal: Disposal,
    private val transaction: TransactionTemplate,
    private val notices: MaterialNotices,
    private val events: DomainEvents,
) : UploadReceiver {
    private val log = LoggerFactory.getLogger(javaClass)
    override val kind = UploadKind.MEDIA_RECORD
    override val bucket = MEDIA_BUCKET

    override fun lock(fileId: UUID) = records.lockById(fileId) != null

    override fun problemWith(fileId: UUID, upload: StoredObject, start: ByteArray) =
        policy.problemWithMaterial(UploadedFile(records.getOrThrow(fileId).name, upload.size, upload.contentType, start))

    override fun accept(fileId: UUID, objectKey: String, upload: StoredObject): Boolean {
        val record = records.getOrThrow(fileId)
        val current = record.file
        if (current != null) {
            if (current.etag == upload.etag && current.contentType == upload.contentType) return false
            dispose(record)
        }
        record.replaceFile(StoredFile(objectKey, upload.etag, upload.size, upload.contentType))
        events.publish(MediaRecordFileCreatedEvent(fileId))
        if (current == null) notices.fileArrived(fileId)
        return true
    }

    /** The current file, if there is one, stays. */
    override fun reject(fileId: UUID, problem: InvalidInputException, notifyOwner: Boolean) {
        if (!notifyOwner) return
        val creatorId = records.getOrThrow(fileId).creatorId
        if (creatorId == DELETED_USER) return
        events.publish(NotificationEvent(null, listOf(creatorId), ServerSource.MEDIA, "Upload rejected", null, problem.message!!))
    }

    /** A record without a file is of no use. */
    override fun giveUp(fileId: UUID) {
        val record = records.lockById(fileId)?.takeIf { it.file == null } ?: return
        records.delete(record)
        events.publish(MediaRecordDeletedEvent(fileId))
    }

    private fun dispose(record: MediaRecordEntity) {
        val key = record.file?.key ?: return
        disposal.dispose(MEDIA_BUCKET, listOf(key, pdfKey(key)))
        // a conversion may be running and store its result only later
        disposal.dispose(MEDIA_BUCKET, listOf(uncheckedPdfKey(key)), after = Duration.ofDays(1))
    }

    /** The caller has locked the record. */
    fun delete(record: MediaRecordEntity) {
        val id = record.id!!
        dispose(record)
        // their addresses may still be used: the job goes on watching them
        disposal.dispose(MEDIA_BUCKET, pending.ofFiles(listOf(id)).map { it.objectKey })
        records.delete(record)
        events.publish(MediaRecordDeletedEvent(id))
    }

    /** The record is given up if no file comes within a day. */
    fun expectUpload(id: UUID): String = pending.expect(kind, id)

    /** An address that takes one file of exactly [size] bytes. */
    fun uploadUrl(record: MediaRecord, size: Long): String {
        policy.requireAcceptable(policy.problemWithMaterial(UploadedFile(record.name, size)), size)
        return storage.uploadUrl(MEDIA_BUCKET, expectUpload(record.id), size, UPLOAD_VALIDITY).toString()
    }

    @Transactional(readOnly = true)
    fun downloadUrls(ids: List<UUID>): Map<UUID, String> = records.findAllById(ids).associate { it.id!! to downloadUrl(it) }

    /** Blank until a file has been uploaded. */
    fun downloadUrl(record: MediaRecordEntity): String {
        val file = record.file ?: return ""
        val downloadAs = fileName(record.name, file).takeUnless { mayBeShown(file.contentType) }
        return storage.downloadUrl(MEDIA_BUCKET, file.key, DOWNLOAD_VALIDITY, downloadAs = downloadAs).toString()
    }

    /** Addresses that save the file under the name of its record. Records without a file are left out. */
    @Transactional(readOnly = true)
    fun attachmentUrls(ids: List<UUID>): Map<UUID, String> = records.findAllById(ids).mapNotNull { record ->
        record.file?.let { file ->
            record.id!! to storage.downloadUrl(MEDIA_BUCKET, file.key, DOWNLOAD_VALIDITY, downloadAs = fileName(record.name, file)).toString()
        }
    }.toMap()

    /** Records can be called "First lecture", but without an extension no computer knows how to open the file. */
    private fun fileName(name: String, file: StoredFile): String {
        val type = file.contentType?.substringBefore(';')?.trim()?.lowercase()
        val extension = EXTENSIONS[type] ?: return name
        val fits = MediaTypeFactory.getMediaTypes(name).any { it.toString() == type }
        return if (fits) name else "$name.$extension"
    }

    /** Addresses of the PDF of each document or presentation that is one or has been converted. */
    @Transactional(readOnly = true)
    fun pdfUrls(ids: List<UUID>): Map<UUID, String> =
        records.findAllById(ids).mapNotNull { record -> pdfUrl(record)?.let { record.id!! to it } }.toMap()

    fun pdfUrl(record: MediaRecordEntity): String? {
        val file = record.file ?: return null
        return when {
            record.type != MediaType.DOCUMENT && record.type != MediaType.PRESENTATION -> null
            file.contentType?.substringBefore(';')?.trim().equals(PDF, ignoreCase = true) -> downloadUrl(record)
            record.pdfStored -> storage.downloadUrl(MEDIA_BUCKET, pdfKey(file.key), DOWNLOAD_VALIDITY).toString()
            else -> null
        }
    }

    @Transactional(readOnly = true)
    fun internalDownloadUrl(id: UUID, validFor: Duration) = storage.downloadUrl(MEDIA_BUCKET, currentKey(id), validFor, internal = true)

    @Transactional(readOnly = true)
    fun internalPdfUploadUrl(id: UUID, validFor: Duration) =
        storage.uploadUrl(MEDIA_BUCKET, uncheckedPdfKey(currentKey(id)), validFor, internal = true)

    /**
     * Takes over the PDF that a service made. That service opens files nobody has checked, so what it stores is checked and
     * copied like an upload: it cannot be anything but a PDF, and not change any more. Not to be called in a transaction.
     */
    fun pdfStored(id: UUID) {
        val key = records.findByIdOrNull(id)?.file?.key ?: return
        val uploaded = storage.stat(MEDIA_BUCKET, uncheckedPdfKey(key)) ?: return
        val isPdf = uploaded.contentType == PDF && uploaded.size <= MAX_PDF_SIZE &&
            storage.firstBytes(MEDIA_BUCKET, uncheckedPdfKey(key), SIGNATURE_LENGTH)?.let { looksLike("pdf", it) } == true
        val copied = isPdf && storage.copy(MEDIA_BUCKET, uncheckedPdfKey(key), pdfKey(key), ifMatch = uploaded.etag)
        storage.delete(MEDIA_BUCKET, uncheckedPdfKey(key))
        if (!copied) return log.warn("Refused the PDF made from media record {}: {}", id, uploaded)
        // the same bytes may have been stored again as another type
        val stored = storage.stat(MEDIA_BUCKET, pdfKey(key))?.contentType == PDF
        transaction.executeWithoutResult {
            val record = records.lockById(id)?.takeIf { it.file?.key == key }
            // the file may have been replaced since
            if (record == null) disposal.dispose(MEDIA_BUCKET, listOf(pdfKey(key))) else record.pdfStored = stored
        }
    }

    private fun currentKey(id: UUID) = records.getOrThrow(id).file?.key ?: throw MeitrexNotFoundException("File", id)

    /** Browsers run scripts in HTML and SVG files, so everything but plain media is saved instead of shown. */
    private fun mayBeShown(contentType: String?): Boolean {
        val type = try { MimeType.valueOf(contentType ?: return false) } catch (_: InvalidMimeTypeException) { return false }
        return type.type == "audio" || type.type == "video" || "${type.type}/${type.subtype}".lowercase() in SHOWN_TYPES
    }

    private fun pdfKey(key: String) = "$key.pdf"
    private fun uncheckedPdfKey(key: String) = "$key.unchecked.pdf"
}
