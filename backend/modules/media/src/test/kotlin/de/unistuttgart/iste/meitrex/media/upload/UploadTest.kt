package de.unistuttgart.iste.meitrex.media.upload

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordDeletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordFileCreatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaFileInfo
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.media.MediaTest
import de.unistuttgart.iste.meitrex.testing.membership
import de.unistuttgart.iste.meitrex.testing.testUser
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class UploadTest(@Autowired val uploads: Uploads, @Autowired val mediaApi: MediaApi) : MediaTest() {
    private val creator = testUser(realmRoles = setOf(LoggedInUser.RealmRole.COURSE_CREATOR))

    private fun create(type: String = "DOCUMENT"): Pair<UUID, String> {
        val created = creator.run("""mutation { createMediaRecord(input: {name: "Week 1", type: $type, contentIds: []}) { id } }""").id("createMediaRecord.id")
        return created to creator.uploadUrl(created)
    }

    private fun confirm(id: UUID) = """mutation { confirmMediaRecordUpload(id: "$id") { contentType fileSize standardizedDownloadUrl } }"""

    /** Runs the job as if [minutes] had passed since the last check. */
    private fun checkAfter(minutes: Int) {
        jdbc.update("update media.pending_upload set started_at = started_at - make_interval(mins => ?), next_check_at = next_check_at - make_interval(mins => ?)", minutes, minutes)
        uploads.checkPending()
    }

    @Test
    fun `a confirmed upload is used at once, and announced once per version`() {
        val (id, url) = create()
        assertThat(creator.errorOf(confirm(id))).isEqualTo("UPLOAD_NOT_FOUND")
        assertThat(mediaApi.fileInfo(id)).isNull()

        storage.upload(url, etag = "v1", size = 7)
        assertThat(creator.run(confirm(id)).text("confirmMediaRecordUpload.contentType")).isEqualTo("application/pdf")
        creator.run(confirm(id)).text("confirmMediaRecordUpload.contentType")
        checkAfter(5)
        assertThat(events.of<MediaRecordFileCreatedEvent>()).containsExactly(MediaRecordFileCreatedEvent(id))
        assertThat(mediaApi.fileInfo(id)).isEqualTo(MediaFileInfo("Week 1", "application/pdf", 7, "v1"))

        assertThat(creator.uploadUrl(id)).isNotEqualTo(url).isEqualTo(creator.uploadUrl(id))
        storage.upload(creator.uploadUrl(id), etag = "v2")
        creator.run(confirm(id)).text("confirmMediaRecordUpload.contentType")
        assertThat(stored()).hasSize(1)
        assertThat(mediaApi.fileInfo(id)!!.etag).isEqualTo("v2")
        assertThat(events.of<MediaRecordFileCreatedEvent>()).hasSize(2)
        assertThat(testUser().errorOf(confirm(id))).isEqualTo("NoAccessToMediaRecordException")
    }

    @Test
    fun `parallel confirmations announce the file once`() {
        val (id, url) = create()
        storage.upload(url)
        Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            pool.invokeAll(List(8) { Callable { uploads.confirm(UploadKind.MEDIA_RECORD, id) } }).forEach { it.get() }
        }
        assertThat(events.of<MediaRecordFileCreatedEvent>()).hasSize(1)
    }

    @Test
    fun `the job finds uploads nobody confirmed`() {
        val (id, url) = create()
        uploads.checkPending()
        assertThat(jdbc.queryForObject("select attempts from media.pending_upload", Int::class.java)).isZero()
        checkAfter(1)
        assertThat(jdbc.queryForObject("select attempts from media.pending_upload", Int::class.java)).isEqualTo(1)
        storage.upload(url, etag = "v1")
        checkAfter(1)
        assertThat(mediaApi.fileInfo(id)!!.etag).isEqualTo("v1")
        storage.upload(creator.uploadUrl(id), etag = "v2")
        checkAfter(1)
        assertThat(mediaApi.fileInfo(id)!!.etag).isEqualTo("v2")
        assertThat(events.of<MediaRecordFileCreatedEvent>()).hasSize(2)
        checkAfter(25 * 60)
        assertThat(count("pending_upload")).isZero()
    }

    @Test
    fun `an address works once, and what arrives there later is removed`() {
        change(MediaSettings.MATERIAL_MAX_SIZE, 1)
        val (id, url) = create()
        storage.upload(url)
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        val before = stored()

        storage.upload(url, etag = "v2")
        assertThat(creator.errorOf(confirm(id))).isEqualTo("UPLOAD_ADDRESS_USED")
        assertThat(stored()).isEqualTo(before)
        storage.upload(url, etag = "v3", size = 5_000_000)
        checkAfter(12 * 60)
        assertThat(stored()).isEqualTo(before)
        assertThat(mediaApi.fileInfo(id)!!.etag).isEqualTo("v1")
        assertThat(events.of<MediaRecordFileCreatedEvent>()).hasSize(1)

        creator.run("""mutation { deleteMediaRecord(id: "$id") }""").id("deleteMediaRecord")
        storage.upload(url, etag = "v4")
        checkAfter(1)
        assertThat(stored()).isEmpty()
        checkAfter(25 * 60)
        assertThat(count("pending_upload")).isZero()
    }

    @Test
    fun `a file exchanged between check and copy is checked itself`() {
        change(MediaSettings.MATERIAL_FILE_TYPES, "pdf")
        val (id, url) = create()
        storage.upload(url)
        storage.beforeCopy = { storage.upload(url, "v2", contentType = "video/mp4") }
        assertThat(creator.errorOf(confirm(id))).isEqualTo("FILE_TYPE_NOT_ALLOWED")
        storage.upload(url)
        storage.beforeCopy = { storage.upload(url, "v1", contentType = "text/html") } // the same bytes
        assertThat(creator.errorOf(confirm(id))).isEqualTo("FILE_TYPE_NOT_ALLOWED")
        assertThat(stored()).isEmpty()
        assertThat(mediaApi.fileInfo(id)).isNull()
    }

    @Test
    fun `changing the record while its file is replaced loses nothing`() {
        val (id, url) = create()
        storage.upload(url)
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        storage.upload(creator.uploadUrl(id), etag = "v2")
        // the rename has read the record, but not written it yet, when the new file is taken over
        val content = UUID.randomUUID()
        val course = UUID.randomUUID()
        val owner = creator.copy(courseMemberships = listOf(membership(course, UserRoleInCourse.ADMINISTRATOR)))
        val linked = mockk<Content>()
        every { linked.id } returns content
        every { linked.metadata.courseId } returns course
        val renameHasRead = CountDownLatch(1)
        every { contents.contentsByIds(listOf(content)) } answers {
            renameHasRead.countDown()
            Thread.sleep(500)
            listOf(linked)
        }
        val rename = CompletableFuture.runAsync {
            owner.run("""mutation { updateMediaRecord(input: {id: "$id", name: "Renamed", type: DOCUMENT, contentIds: ["$content"]}) { id } }""").id("updateMediaRecord.id")
        }
        renameHasRead.await()
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        rename.get()
        assertThat(mediaApi.fileInfo(id)).isEqualTo(MediaFileInfo("Renamed", "application/pdf", 10, "v2"))
        assertThat(stored().keys).containsExactly("media/$fileKey")
    }

    private val fileKey get() = jdbc.queryForObject("select file_key from media.media_record", String::class.java)

    @Test
    fun `a record deleted while its file is copied leaves nothing behind`() {
        val (id, url) = create()
        storage.upload(url)
        storage.afterCopy = { creator.run("""mutation { deleteMediaRecord(id: "$id") }""").id("deleteMediaRecord") }
        assertThat(creator.errorOf(confirm(id))).isEqualTo("NOT_FOUND")
        assertThat(stored()).isEmpty()
    }

    @Test
    fun `a copy nobody took over is deleted later`() {
        val (id, url) = create()
        storage.upload(url)
        storage.afterCopy = { error("The server is stopped") }
        assertThatThrownBy { uploads.confirm(UploadKind.MEDIA_RECORD, id) }.hasMessage("The server is stopped")
        assertThat(stored()).hasSize(2)
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        jdbc.update("update media.disposal set due_at = due_at - interval '2 hours'")
        assertThat(stored().keys).containsExactly("media/$fileKey")
    }

    @Test
    fun `waits longer each time and gives up after a day`() {
        val (id, _) = create()
        val waits = List(12) {
            jdbc.update("update media.pending_upload set next_check_at = now()")
            uploads.checkPending()
            jdbc.queryForObject("select extract(epoch from next_check_at - now()) from media.pending_upload", Double::class.java)!!.roundToInt()
        }
        assertThat(waits).isSorted
        assertThat(waits.first()).isBetween(10, 16)
        assertThat(waits.last()).isBetween(3500, 3600)
        checkAfter(23 * 60)
        assertThat(count("media_record")).isEqualTo(1)
        checkAfter(2 * 60)
        assertThat(count("media_record") + count("pending_upload")).isZero()
        assertThat(events.of<MediaRecordDeletedEvent>()).containsExactly(MediaRecordDeletedEvent(id))
    }

    @Test
    fun `giving up on a replacement keeps the file`() {
        val (id, url) = create()
        storage.upload(url)
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        creator.uploadUrl(id)
        checkAfter(25 * 60)
        checkAfter(25 * 60)
        assertThat(count("pending_upload")).isZero()
        assertThat(mediaApi.fileInfo(id)).isNotNull
        assertThat(stored()).hasSize(1)
    }

    @Test
    fun `a rejected replacement leaves the current file alone`() {
        change(MediaSettings.MATERIAL_FILE_TYPES, "pdf")
        val (id, url) = create()
        storage.upload(url)
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        val before = mediaApi.mediaRecordsByIds(listOf(id)).single().downloadUrl
        val replacement = creator.uploadUrl(id)
        storage.upload(replacement, etag = "wrong", contentType = "video/mp4")
        assertThat(creator.errorOf(confirm(id))).isEqualTo("FILE_TYPE_NOT_ALLOWED")
        storage.upload(replacement, etag = "wrong again", contentType = "video/mp4")
        checkAfter(1)
        assertThat(mediaApi.fileInfo(id)!!.etag).isEqualTo("v1")
        assertThat(mediaApi.mediaRecordsByIds(listOf(id)).single().downloadUrl).isEqualTo(before)
        assertThat(stored().keys).containsExactly(before.removePrefix("public:get/"))
        assertThat(events.of<MediaRecordFileCreatedEvent>()).hasSize(1)

        // the same address works for the right file, and the old object goes
        storage.upload(replacement, etag = "right")
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        assertThat(mediaApi.fileInfo(id)!!.etag).isEqualTo("right")
        assertThat(stored()).hasSize(1)
    }

    @Test
    fun `an old object that could not be deleted does not come back`() {
        val (id, url) = create()
        storage.upload(url)
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        storage.upload(creator.uploadUrl(id), etag = "v2")
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        storage.upload(url, etag = "v1")
        checkAfter(5)
        storage.upload(url, etag = "v1")
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        assertThat(mediaApi.fileInfo(id)!!.etag).isEqualTo("v2")
        assertThat(stored()).hasSize(1)
    }

    @Test
    fun `files that are too large or of the wrong type are rejected and removed`() {
        change(MediaSettings.MATERIAL_MAX_SIZE, 1)
        change(MediaSettings.MATERIAL_FILE_TYPES, "pdf, .mp4")
        val (id, url) = create()
        storage.upload(url, size = 1024 * 1024 + 1)
        assertThat(creator.errorOf(confirm(id))).isEqualTo("FILE_TOO_LARGE")
        storage.upload(url, contentType = "text/html")
        assertThat(creator.errorOf(confirm(id))).isEqualTo("FILE_TYPE_NOT_ALLOWED")
        assertThat(stored()).isEmpty()
        assertThat(events.of<NotificationEvent>() + events.of<MediaRecordFileCreatedEvent>()).isEmpty()

        storage.upload(url, contentType = "text/html")
        checkAfter(1)
        assertThat(events.of<NotificationEvent>().single().userIds).containsExactly(creator.id)
        storage.upload(url, contentType = "video/mp4")
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        assertThat(mediaApi.fileInfo(id)).isNotNull
    }

    @Test
    fun `an address is only for a file of the size that was said, and not for one that is too large`() {
        change(MediaSettings.MATERIAL_MAX_SIZE, 1)
        val (id, _) = create()
        assertThat(creator.uploadUrl(id, size = 1234)).endsWith("&size=1234")
        assertThat(creator.errorOf(createUpload(id, 1024 * 1024 + 1))).isEqualTo("FILE_TOO_LARGE")
        assertThat(creator.errorOf(createUpload(id, 0))).isEqualTo("FILE_EMPTY")
        assertThat(testUser().errorOf(createUpload(id))).isEqualTo("NoAccessToMediaRecordException")
    }

    @Test
    fun `a file that is not what it is called is rejected`() {
        change(MediaSettings.MATERIAL_FILE_TYPES, "pdf")
        val (id, url) = create()
        storage.upload(url, start = "<html><script>")
        assertThat(creator.errorOf(confirm(id))).isEqualTo("FILE_TYPE_NOT_ALLOWED")
        assertThat(stored()).isEmpty()
        storage.upload(url)
        creator.run(confirm(id)).text("confirmMediaRecordUpload.contentType")
    }

    @Test
    fun `what a service stores as the PDF of a file has to be one, and stays as it was checked`() {
        val (id, url) = create()
        storage.upload(url, contentType = "application/msword")
        creator.run(confirm(id))
        val pdfUrl = mediaApi.standardizedUploadUrl(id).toString()
        fun shown() = mediaApi.mediaRecordsByIds(listOf(id)).single().standardizedDownloadUrl
        for (store in listOf({ storage.upload(pdfUrl, start = "<html>") }, { storage.upload(pdfUrl, contentType = "text/html") })) {
            store()
            mediaApi.standardizedFileStored(id)
            assertThat(shown()).isNull()
            assertThat(stored()).hasSize(1)
        }
        storage.upload(pdfUrl)
        mediaApi.standardizedFileStored(id)
        val key = shown()!!.substringAfter("get/")
        storage.upload(pdfUrl, etag = "v2", start = "<html>")
        assertThat(storage.objects.getValue(key).etag).isEqualTo("v1")
    }

    @Test
    fun `an Office file gets the PDF the ai module stores, until it is replaced`() {
        val (id, url) = create()
        val office = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        storage.upload(url, contentType = office)
        creator.run(confirm(id)).path("confirmMediaRecordUpload.standardizedDownloadUrl").valueIsNull()

        val pdfUrl = mediaApi.standardizedUploadUrl(id).toString()
        assertThat(pdfUrl).startsWith("internal:put/media/$id/").endsWith(".unchecked.pdf")
        mediaApi.standardizedFileStored(id)
        creator.run(confirm(id)).path("confirmMediaRecordUpload.standardizedDownloadUrl").valueIsNull()
        storage.upload(pdfUrl)
        mediaApi.standardizedFileStored(id)
        assertThat(creator.run(confirm(id)).text("confirmMediaRecordUpload.standardizedDownloadUrl")).isEqualTo(pdfUrl.replace("internal:put", "public:get").replace(".unchecked", ""))
        assertThat(mediaApi.mediaRecordsByIds(listOf(id)).single().standardizedDownloadUrl).isEqualTo(pdfUrl.replace("internal:put", "public:get").replace(".unchecked", ""))

        storage.upload(creator.uploadUrl(id), etag = "v2", contentType = office)
        creator.run(confirm(id)).path("confirmMediaRecordUpload.standardizedDownloadUrl").valueIsNull()
        assertThat(stored()).hasSize(1)
        storage.upload(creator.uploadUrl(id), etag = "v3", contentType = "application/pdf")
        assertThat(creator.run(confirm(id)).text("confirmMediaRecordUpload.standardizedDownloadUrl")).startsWith("public:get/media/$id/").doesNotEndWith(".pdf")
    }
}
