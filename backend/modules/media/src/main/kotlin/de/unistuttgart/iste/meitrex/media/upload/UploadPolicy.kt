package de.unistuttgart.iste.meitrex.media.upload

import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.http.InvalidMediaTypeException
import org.springframework.http.MediaType
import org.springframework.http.MediaTypeFactory
import org.springframework.stereotype.Component
import java.util.UUID

private const val MB = 1024L * 1024

/** What has arrived, or is about to: then [contentType] and [start] are not known yet. */
class UploadedFile(val name: String, val size: Long, val contentType: String? = null, val start: ByteArray? = null)

/** Kept: they join emoji and Persian or Indic letters. */
private const val JOINERS = "\u200C\u200D"

/** Without what nobody sees: some of it cannot be stored, and some shows "photo-gpj.exe" as "photo-exe.jpg". */
fun cleanFileName(name: String): String =
    name.filterNot { it.isISOControl() || it.category == CharCategory.FORMAT && it !in JOINERS }.trim()

/**
 * Which files we accept. Checked before an address is handed out, which then takes only a file of the size that was said,
 * and again with what has arrived.
 */
@Component
class UploadPolicy(private val settings: SettingsService) {
    fun problemWithMaterial(file: UploadedFile): InvalidInputException? =
        tooLarge(settings.get(MediaSettings.MATERIAL_MAX_SIZE), file)
            // before the upload only its name is known, and that need not have an extension
            ?: if (file.start == null) null else wrongType(settings.get(MediaSettings.MATERIAL_FILE_TYPES), file)

    fun problemWithSubmission(courseId: UUID, file: UploadedFile): InvalidInputException? =
        wrongType(settings.get(MediaSettings.SUBMISSION_FILE_TYPES, courseId), file)
            ?: tooLarge(settings.get(MediaSettings.SUBMISSION_MAX_SIZE, courseId), file)

    /** For an address that is about to be handed out. */
    fun requireAcceptable(problem: InvalidInputException?, size: Long) {
        if (size <= 0) throw InvalidInputException("The file is empty.", "FILE_EMPTY")
        problem?.let { throw it }
    }

    /** What one student may hand in for one exercise, in MB; never less than one file may have. */
    fun submissionTotalMb(courseId: UUID): Int =
        maxOf(settings.get(MediaSettings.SUBMISSION_TOTAL_SIZE, courseId), settings.get(MediaSettings.SUBMISSION_MAX_SIZE, courseId))

    private fun wrongType(setting: String, file: UploadedFile): InvalidInputException? {
        val allowed = setting.split(',', ';', ' ', '\n').map { it.trim().removePrefix(".").lowercase() }.filter { it.isNotEmpty() }
        if (allowed.isEmpty()) return null
        val extension = file.name.substringAfterLast('.', "").lowercase().takeIf { it in allowed }
            ?: allowed.find { it.isTypeOf(file.contentType) }
            ?: return InvalidInputException("\"${file.name}\" is not of an allowed file type (${allowed.joinToString()}).", "FILE_TYPE_NOT_ALLOWED")
        if (file.start == null || looksLike(extension, file.start)) return null
        return InvalidInputException("\"${file.name}\" is not a real ${extension.uppercase()} file. Save it in this format again.", "FILE_TYPE_NOT_ALLOWED")
    }

    /** Material may have been renamed from "slides.pdf" to "First lecture". The receiver is a file name extension. */
    private fun String.isTypeOf(contentType: String?): Boolean {
        val type = try { MediaType.parseMediaType(contentType ?: return false) } catch (_: InvalidMediaTypeException) { return false }
        return MediaTypeFactory.getMediaTypes("file.$this").any { it.equalsTypeAndSubtype(type) }
    }

    private fun tooLarge(limitMb: Int, file: UploadedFile): InvalidInputException? =
        if (file.size <= limitMb * MB) null else InvalidInputException("\"${file.name}\" is larger than $limitMb MB.", "FILE_TOO_LARGE")
}
