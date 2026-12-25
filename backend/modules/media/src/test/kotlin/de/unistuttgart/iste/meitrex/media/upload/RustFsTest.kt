package de.unistuttgart.iste.meitrex.media.upload

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordFileCreatedEvent
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaFileInfo
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.superUser
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.http.ContentDisposition
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.TestPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID

/** The whole way of a file through a real store, with a browser's HTTP requests. */
@ModuleTest
@TestPropertySource(properties = ["meitrex.media.upload-check-interval=PT1S"])
class RustFsTest(
    @Autowired val api: GraphQlApi,
    @Autowired val events: PublishedEvents,
    @Autowired val storage: ObjectStorage,
    @Autowired val mediaApi: MediaApi,
    @Autowired val buckets: Buckets,
    @Autowired val jdbc: JdbcTemplate,
) {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    @MockkBean
    lateinit var contents: ContentApi

    private val user = superUser()
    private val http = HttpClient.newHttpClient()

    private fun put(url: URI, body: String, contentType: String = "application/pdf") = http.send(
        HttpRequest.newBuilder(url).header("Content-Type", contentType).header("Origin", ORIGIN)
            .PUT(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun get(url: URI) = http.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.ofString())

    /** The address is for the text "first". */
    private fun create(): Pair<UUID, URI> {
        val created = api.asUser(user).document("""mutation { createMediaRecord(input: {name: "a.pdf", type: DOCUMENT, contentIds: []}) { id } }""").execute()
        val id = created.path("createMediaRecord.id").entity(UUID::class.java).get()
        return id to uploadUrl(id, "first")
    }

    private fun uploadUrl(id: UUID, body: String) = URI(
        api.asUser(user).document("""mutation { createMediaRecordUpload(id: "$id", fileSize: ${body.length}) }""").execute()
            .path("createMediaRecordUpload").entity(String::class.java).get(),
    )

    private fun confirm(id: UUID) =
        api.asUser(user).document("""mutation { confirmMediaRecordUpload(id: "$id") { downloadUrl standardizedDownloadUrl } }""").execute()

    @Test
    fun `upload, confirm, download, replace, delete`() {
        buckets.ensure()
        val (id, uploadUrl) = create()
        confirm(id).errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("UPLOAD_NOT_FOUND") }

        val response = put(uploadUrl, "first")
        assertThat(response.statusCode()).describedAs(response.body()).isEqualTo(200)
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isPresent
        val confirmed = confirm(id)
        val firstDownload = URI(confirmed.path("confirmMediaRecordUpload.downloadUrl").entity(String::class.java).get())
        assertThat(get(firstDownload).body()).isEqualTo("first")
        assertThat(get(firstDownload).headers().firstValue("Content-Type")).hasValue("application/pdf")
        assertThat(mediaApi.fileInfo(id)).usingRecursiveComparison().ignoringFields("etag").isEqualTo(MediaFileInfo("a.pdf", "application/pdf", 5, ""))
        assertThat(get(mediaApi.internalDownloadUrl(id)).body()).isEqualTo("first")

        // nobody confirms the second version: the job finds it
        val firstEtag = mediaApi.fileInfo(id)!!.etag
        put(uploadUrl(id, "second"), "second")
        await().atMost(Duration.ofSeconds(60)).untilAsserted { assertThat(mediaApi.fileInfo(id)!!.etag).isNotEqualTo(firstEtag) }
        assertThat(events.of<MediaRecordFileCreatedEvent>()).hasSize(2)

        assertThat(get(mediaApi.internalDownloadUrl(id)).body()).isEqualTo("second")
        await().atMost(Duration.ofSeconds(30)).untilAsserted { assertThat(get(firstDownload).statusCode()).isEqualTo(404) }

        val key = "$id/" + mediaApi.internalDownloadUrl(id).path.substringAfterLast('/')
        assertThat(put(mediaApi.standardizedUploadUrl(id), "%PDF-1.7").statusCode()).isEqualTo(200)
        mediaApi.standardizedFileStored(id)
        assertThat(storage.stat(MEDIA_BUCKET, "$key.pdf")!!.size).isEqualTo(8)
        api.asUser(user).document("""mutation { deleteMediaRecord(id: "$id") }""").executeAndVerify()
        await().atMost(Duration.ofSeconds(30)).untilAsserted {
            assertThat(storage.stat(MEDIA_BUCKET, key)).isNull()
            assertThat(storage.stat(MEDIA_BUCKET, "$key.pdf")).isNull()
        }
    }

    @Test
    fun `a second upload to the address of a record changes nothing`() {
        buckets.ensure()
        val (id, uploadUrl) = create()
        put(uploadUrl, "first")
        confirm(id).path("confirmMediaRecordUpload.downloadUrl").hasValue()
        assertThat(put(uploadUrl, "other").statusCode()).isEqualTo(200)
        assertThat(get(mediaApi.internalDownloadUrl(id)).body()).isEqualTo("first")
        assertDiscarded(MEDIA_BUCKET, uploadUrl)
        assertThat(get(mediaApi.internalDownloadUrl(id)).body()).isEqualTo("first")
        assertThat(events.of<MediaRecordFileCreatedEvent>()).hasSize(1)
    }

    @Test
    fun `a submission stays as it was handed in, and nothing counts after the deadline`() {
        buckets.ensure()
        val exercise = UUID.randomUUID()
        jdbc.update("insert into media.submission_exercise values (?, ?, now() + interval '1 day')", exercise, UUID.randomUUID())
        fun run(document: String) = api.asUser(user).document(document).execute()
        fun GraphQlTester.Response.text(path: String) = path(path).entity(String::class.java).get()
        fun confirm(file: String) = run("""mutation { confirmSubmissionFileUpload(fileId: "$file") { downloadUrl } }""")
        val solution = run("""mutation { uploadSolution(solution: {courseId: "$exercise", submissionExerciseId: "$exercise"}) { id } }""").text("uploadSolution.id")
        val (file, late) = List(2) {
            val created = run("""mutation { createSolutionFile(name: "a.pdf", solutionId: "$solution", assessmentId: "$exercise", fileSize: 8) { id uploadUrl } }""")
            created.text("createSolutionFile.id") to URI(created.text("createSolutionFile.uploadUrl"))
        }
        put(file.second, "%PDF-1.7")
        val download = URI(confirm(file.first).text("confirmSubmissionFileUpload.downloadUrl"))

        jdbc.update("update media.submission_exercise set end_date = now() - interval '5 minutes'")
        assertThat(put(file.second, "<html>  ", "text/html").statusCode()).isEqualTo(200)
        assertThat(get(download).body()).isEqualTo("%PDF-1.7")
        assertDiscarded(SUBMISSION_BUCKET, file.second)
        assertThat(get(download).body()).isEqualTo("%PDF-1.7")

        assertThat(put(late.second, "%PDF-1.4").statusCode()).isEqualTo(200)
        assertDiscarded(SUBMISSION_BUCKET, late.second)
        assertThat(jdbc.queryForList("select id::text from media.submission_file", String::class.java)).containsExactly(file.first)
    }

    /** The job does it. */
    private fun assertDiscarded(bucket: String, uploadUrl: URI) {
        jdbc.update("update media.pending_upload set next_check_at = now()")
        await().atMost(Duration.ofSeconds(30)).untilAsserted { assertThat(storage.stat(bucket, "uploads/" + uploadUrl.path.substringAfter("/uploads/"))).isNull() }
    }

    @Test
    fun `copies only the version that was checked, and deletes many at once`() {
        buckets.ensure()
        storage.put(MEDIA_BUCKET, "from", "x".byteInputStream(), 1, "video/mp4")
        val etag = storage.stat(MEDIA_BUCKET, "from")!!.etag
        assertThat(storage.copy(MEDIA_BUCKET, "from", "to", ifMatch = "0".repeat(32))).isFalse()
        assertThat(storage.copy(MEDIA_BUCKET, "missing", "to", ifMatch = etag)).isFalse()
        assertThat(storage.stat(MEDIA_BUCKET, "to")).isNull()
        assertThat(storage.copy(MEDIA_BUCKET, "from", "to", ifMatch = etag)).isTrue()
        assertThat(storage.stat(MEDIA_BUCKET, "to")!!.contentType).isEqualTo("video/mp4")
        storage.deleteAll(MEDIA_BUCKET, listOf("from", "missing", "to"))
        assertThat(storage.stat(MEDIA_BUCKET, "from") ?: storage.stat(MEDIA_BUCKET, "to")).isNull()
    }

    @Test
    fun `a record can be opened or saved under its name`() {
        buckets.ensure()
        val (id, uploadUrl) = create()
        put(uploadUrl, "first")
        confirm(id).path("confirmMediaRecordUpload.downloadUrl").hasValue()
        fun disposition(name: String, field: String): ContentDisposition? {
            jdbc.update("update media.media_record set name = ?", name)
            val url = api.asUser(user).document("""{ mediaRecordsByIds(ids: ["$id"]) { $field } }""").execute()
                .path("mediaRecordsByIds[0].$field").entity(String::class.java).get()
            val response = get(URI(url))
            assertThat(response.body()).isEqualTo("first")
            return response.headers().firstValue("Content-Disposition").map(ContentDisposition::parse).orElse(null)
        }
        assertThat(disposition("Übung 1.pdf", "downloadUrl")).isNull()
        for ((name, saved) in listOf("Übung 1.pdf" to "Übung 1.pdf", "1. Vorlesung" to "1. Vorlesung.pdf")) {
            val header = disposition(name, "attachmentUrl")!!
            assertThat(header.isAttachment).isTrue()
            assertThat(header.filename).isEqualTo(saved)
        }
    }

    @Test
    fun `a manipulated or foreign address is refused`() {
        buckets.ensure()
        val (id, uploadUrl) = create()
        assertThat(put(URI(uploadUrl.toString().replace("$id", "${UUID.randomUUID()}")), "first").statusCode()).isEqualTo(403)
        assertThat(get(URI(uploadUrl.toString().substringBefore('?'))).statusCode()).isEqualTo(403)
    }

    @Test
    fun `an address for a size takes only that many bytes`() {
        buckets.ensure()
        val url = storage.uploadUrl(MEDIA_BUCKET, "sized", size = 3)
        assertThat(put(url, "four").statusCode()).isEqualTo(403)
        assertThat(put(url, "ab").statusCode()).isEqualTo(403)
        assertThat(storage.stat(MEDIA_BUCKET, "sized")).isNull()
        val response = put(url, "abc")
        assertThat(response.statusCode()).describedAs(response.body()).isEqualTo(200)
        assertThat(storage.stat(MEDIA_BUCKET, "sized")!!.size).isEqualTo(3)
    }

    @Test
    fun `a download keeps a name with umlauts`() {
        buckets.ensure()
        storage.put(SUBMISSION_BUCKET, "key", "x".byteInputStream(), 1, "application/pdf")
        val response = get(storage.downloadUrl(SUBMISSION_BUCKET, "key", downloadAs = "Lösung 1.pdf"))
        assertThat(response.statusCode()).describedAs(response.body()).isEqualTo(200)
        assertThat(response.headers().firstValue("Content-Disposition")).hasValueSatisfying {
            assertThat(ContentDisposition.parse(it).filename).isEqualTo("Lösung 1.pdf")
        }
    }

    companion object {
        private const val ORIGIN = "http://localhost:3005"

        private val rustfs = GenericContainer("rustfs/rustfs:1.1.0")
            .withEnv("RUSTFS_ACCESS_KEY", "test-access")
            .withEnv("RUSTFS_SECRET_KEY", "test-secret-key")
            .withEnv("RUSTFS_CORS_ALLOWED_ORIGINS", ORIGIN)
            .withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/health/ready").forPort(9000).withStartupTimeout(Duration.ofMinutes(2)))

        @JvmStatic
        @DynamicPropertySource
        fun storage(registry: DynamicPropertyRegistry) {
            rustfs.start()
            registry.add("meitrex.storage.endpoint") { "http://${rustfs.host}:${rustfs.getMappedPort(9000)}" }
            registry.add("meitrex.storage.access-key") { "test-access" }
            registry.add("meitrex.storage.secret-key") { "test-secret-key" }
        }
    }
}
