package de.unistuttgart.iste.meitrex.media.submission

import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.File
import de.unistuttgart.iste.meitrex.generated.dto.Status
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.media.upload.DOWNLOAD_VALIDITY
import de.unistuttgart.iste.meitrex.media.upload.Disposal
import de.unistuttgart.iste.meitrex.media.upload.PendingUploads
import de.unistuttgart.iste.meitrex.media.upload.SUBMISSION_BUCKET
import de.unistuttgart.iste.meitrex.media.upload.UPLOAD_VALIDITY
import de.unistuttgart.iste.meitrex.media.upload.UploadKind
import de.unistuttgart.iste.meitrex.media.upload.UploadPolicy
import de.unistuttgart.iste.meitrex.media.upload.UploadReceiver
import de.unistuttgart.iste.meitrex.media.upload.UploadedFile
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage
import de.unistuttgart.iste.meitrex.platform.storage.StoredObject
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.UUID

/** Files of exercises and solutions. They are not replaced: a new version is a new file. */
@Service
class SubmissionFiles(
    private val files: SubmissionFileRepository,
    private val solutions: SolutionRepository,
    private val storage: ObjectStorage,
    private val policy: UploadPolicy,
    private val pending: PendingUploads,
    private val disposal: Disposal,
    private val events: DomainEvents,
    private val settings: SettingsService,
) : UploadReceiver {
    override val kind = UploadKind.SUBMISSION_FILE
    override val bucket = SUBMISSION_BUCKET

    /** The hand-in first, as everywhere: whoever grades it holds this lock, and we wait for the result. */
    override fun lock(fileId: UUID): Boolean {
        files.findSolutionId(fileId)?.let(solutions::lockById)
        return files.lockById(fileId) != null
    }

    override fun problemWith(fileId: UUID, upload: StoredObject, start: ByteArray): InvalidInputException? {
        val file = files.getOrThrow(fileId)
        val uploaded = UploadedFile(file.name, upload.size, upload.contentType, start)
        val solution = file.solution ?: return policy.problemWithMaterial(uploaded)
        val exercise = solution.exercise
        if (solution.status != Status.pending) return alreadyGraded()
        // the address may outlive the deadline; what counts is when the file arrived, not when we noticed it
        if (upload.lastModified > exercise.endDate.toInstant() + UPLOAD_GRACE) return tooLate()
        return policy.problemWithSubmission(exercise.courseId, uploaded)
    }

    override fun accept(fileId: UUID, objectKey: String, upload: StoredObject): Boolean {
        val file = files.getOrThrow(fileId)
        file.objectKey = objectKey
        file.size = upload.size
        return true
    }

    override fun reject(fileId: UUID, problem: InvalidInputException, notifyOwner: Boolean) {
        val file = files.getOrThrow(fileId)
        val exercise = file.exercise ?: file.solution!!.exercise
        remove(file)
        if (!notifyOwner || file.uploaderId == DELETED_USER) return
        val link = "/courses/${exercise.courseId}/submissions/${exercise.id}"
        events.publish(
            NotificationEvent(exercise.courseId, listOf(file.uploaderId), ServerSource.MEDIA, "Upload rejected", link, problem.message!!),
        )
    }

    override fun giveUp(fileId: UUID) {
        files.lockById(fileId)?.takeIf { it.objectKey == null }?.let(::remove)
    }

    /** Counts the addresses, because each may bring a file into the store for a while, even if its entry is deleted at once. */
    fun hasTooManyUploads(userId: UUID) = settings.isReached(MediaSettings.SUBMISSION_UPLOADS, pending.recentOf(userId).toLong())

    /** [ofFiles] null: everywhere. */
    fun forgetUploader(userId: UUID, ofFiles: Collection<UUID>? = null) = pending.forgetOwner(userId, ofFiles)

    /** Saves the file and returns the address to upload it to. */
    fun add(file: SubmissionFileEntity): File {
        val saved = files.save(file)
        val uploadKey = pending.expect(kind, saved.id!!, ownerId = saved.solution?.userId)
        return toDto(saved).copy(uploadUrl = storage.uploadUrl(SUBMISSION_BUCKET, uploadKey, saved.size, UPLOAD_VALIDITY).toString())
    }

    fun delete(file: SubmissionFileEntity): File {
        if (!dispose(listOf(file.id!!))) throw MeitrexNotFoundException("File", file.id!!) // a double click
        remove(file)
        return File(file.id!!, name = file.name, uploaded = false)
    }

    private fun remove(file: SubmissionFileEntity) {
        (file.exercise?.files ?: file.solution!!.files).remove(file)
        files.delete(file)
    }

    /** Locks files that are about to be deleted and has their content removed. False if they are gone already. */
    fun dispose(ids: Collection<UUID>): Boolean {
        if (ids.isEmpty()) return false
        val keys = files.lockObjectKeys(ids).ifEmpty { return false }
        // the addresses of uploads may still be used: the job goes on watching them
        disposal.dispose(SUBMISSION_BUCKET, keys.filterNotNull() + pending.ofFiles(ids).map { it.objectKey })
        return true
    }

    /** Downloads are saved under their name and never shown, since a student may upload anything. */
    fun toDto(file: SubmissionFileEntity) = File(
        id = file.id!!,
        name = file.name,
        uploaded = file.objectKey != null,
        downloadUrl = file.objectKey?.let {
            storage.downloadUrl(SUBMISSION_BUCKET, it, DOWNLOAD_VALIDITY, downloadAs = file.name).toString()
        },
    )
}

/** For uploads that were still running at the deadline. */
private val UPLOAD_GRACE: Duration = Duration.ofMinutes(1)

internal fun alreadyGraded() = InvalidInputException(
    "This hand-in has been graded, so its files can't be changed any more. Ask your tutor if you need to change something.", "ALREADY_GRADED",
)

internal fun tooLate() = InvalidInputException("The due date has passed.", "DEADLINE_PASSED")
