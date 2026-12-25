package de.unistuttgart.iste.meitrex.media

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.media.upload.Disposal
import de.unistuttgart.iste.meitrex.platform.settings.Setting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage
import de.unistuttgart.iste.meitrex.platform.storage.StoredObject
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.TestPropertySource
import java.io.InputStream
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** An object store in memory. Addresses show what they are for. */
@Primary
class FakeStorage : ObjectStorage {
    val objects = ConcurrentHashMap<String, StoredObject>()

    /** What a browser does with an upload address. */
    fun upload(
        url: String, etag: String = "v1", size: Long = 10, contentType: String? = "application/pdf", at: Instant = Instant.now(), start: String = "%PDF-1.7",
    ) {
        val key = url.substringAfter(":put/").substringBefore("&size=")
        starts[key] = start.toByteArray(Charsets.ISO_8859_1)
        objects[key] = StoredObject(size, contentType, etag, at)
    }

    private val starts = ConcurrentHashMap<String, ByteArray>()

    /** Runs before the next copy, to do something between check and copy. */
    var beforeCopy: (() -> Unit)? = null

    /** Runs after the next copy, before the file is taken over. */
    var afterCopy: (() -> Unit)? = null

    override fun copy(bucket: String, fromKey: String, toKey: String, ifMatch: String): Boolean {
        beforeCopy?.also { beforeCopy = null }?.invoke()
        val from = objects["$bucket/$fromKey"]?.takeIf { it.etag == ifMatch } ?: return false
        objects["$bucket/$toKey"] = from
        starts["$bucket/$toKey"] = starts.getValue("$bucket/$fromKey")
        afterCopy?.also { afterCopy = null }?.invoke()
        return true
    }

    override fun deleteAll(bucket: String, keys: Collection<String>) = keys.forEach { delete(bucket, it) }

    override fun ensureBucket(bucket: String) = Unit
    override fun put(bucket: String, key: String, content: InputStream, size: Long, contentType: String) = error("unused")
    override fun open(bucket: String, key: String) = error("unused")
    override fun firstBytes(bucket: String, key: String, count: Int) = starts["$bucket/$key"]?.takeIf { objects.containsKey("$bucket/$key") }
    override fun stat(bucket: String, key: String) = objects["$bucket/$key"]
    override fun delete(bucket: String, key: String) {
        objects.remove("$bucket/$key")
    }

    override fun uploadUrl(bucket: String, key: String, validFor: Duration, internal: Boolean) = url("put", bucket, key, internal)
    override fun uploadUrl(bucket: String, key: String, size: Long, validFor: Duration) = URI(url("put", bucket, key, false).toString() + "&size=$size")
    override fun downloadUrl(bucket: String, key: String, validFor: Duration, internal: Boolean, downloadAs: String?) =
        url(if (downloadAs == null) "get" else "save", bucket, key, internal)

    private fun url(verb: String, bucket: String, key: String, internal: Boolean) = URI("${if (internal) "internal" else "public"}:$verb/$bucket/$key")
}

/** One application context for all tests that do without a real store. The jobs only run when a test calls them. */
@ModuleTest
@Import(FakeStorage::class)
@TestPropertySource(properties = ["meitrex.media.upload-check-interval=PT1H", "meitrex.media.notice-check-interval=PT1H"])
abstract class MediaTest {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    @MockkBean
    lateinit var contents: ContentApi

    @Autowired
    lateinit var storage: FakeStorage

    @Autowired
    lateinit var disposal: Disposal

    @Autowired
    lateinit var api: GraphQlApi

    @Autowired
    lateinit var events: PublishedEvents

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Autowired
    lateinit var settings: SettingsService

    private val courseByContent = mutableMapOf<UUID, UUID>()

    /** Contents students may not work on yet. */
    val locked = mutableSetOf<UUID>()
    private val changedSettings = mutableSetOf<Setting<*>>()

    @BeforeEach
    fun contentsBelongToCourses() {
        every { contents.contentsByIds(any()) } answers {
            firstArg<List<UUID>>().filter { it in courseByContent }.map { contentId ->
                mockk<Content> {
                    every { id } returns contentId
                    every { metadata.courseId } returns courseByContent.getValue(contentId)
                    every { metadata.chapterId } returns courseByContent.getValue(contentId)
                    every { metadata.name } returns "Week 1"
                }
            }
        }
        every { contents.isAvailableToBeWorkedOn(any(), any()) } answers { firstArg() !in locked }
        every { contents.contentIdsAvailableTo(any(), any()) } answers {
            courseByContent.filterValues { it in secondArg<List<UUID>>() }.keys.toList() - locked
        }
        every { contents.courseIdOfContent(any()) } answers { courseByContent.getValue(firstArg()) }
    }

    @AfterEach
    fun cleanUp() {
        storage.objects.clear()
        storage.beforeCopy = null
        storage.afterCopy = null
        changedSettings.forEach { settings.reset(it.key, null) }
    }

    fun contentIn(courseId: UUID): UUID = UUID.randomUUID().also { courseByContent[it] = courseId }

    fun <T : Any> change(setting: Setting<T>, value: T) {
        settings.set(setting.key, setting.write(value), null)
        changedSettings += setting
    }

    fun LoggedInUser.run(document: String, vararg variables: Pair<String, Any?>): GraphQlTester.Response =
        api.asUser(this).document(document).also { request -> variables.forEach { (name, value) -> request.variable(name, value) } }.execute()

    /** The name of the exception, or the error code if there is one. */
    fun LoggedInUser.errorOf(document: String, vararg variables: Pair<String, Any?>): String {
        var error = ""
        run(document, *variables).errors().satisfy { errors ->
            assertThat(errors).hasSize(1)
            error = (errors.single().extensions["code"] ?: errors.single().extensions["exception"]).toString()
        }
        return error
    }

    fun GraphQlTester.Response.text(path: String): String = path(path).entity(String::class.java).get()
    fun GraphQlTester.Response.id(path: String): UUID = path(path).entity(UUID::class.java).get()
    fun GraphQlTester.Response.texts(path: String): List<String> = path(path).entityList(String::class.java).get()
    fun GraphQlTester.Response.ids(path: String): List<UUID> = path(path).entityList(UUID::class.java).get()

    /** A new address for the file of the record. */
    fun LoggedInUser.uploadUrl(record: UUID, size: Long = 10) = run(createUpload(record, size)).text("createMediaRecordUpload")

    fun createUpload(record: UUID, size: Long = 10) = """mutation { createMediaRecordUpload(id: "$record", fileSize: $size) }"""

    /** What the store holds once everything that is due has been deleted. */
    fun stored(): Map<String, StoredObject> {
        disposal.disposeDue()
        return storage.objects.toMap()
    }

    /** Waits until every listener has succeeded. */
    fun allEventsHandled() = eventually {
        assertThat(jdbc.queryForList("select listener_id || ' ' || status from platform.event_publication", String::class.java)).isEmpty()
    }

    fun eventually(assertion: () -> Unit) = await().atMost(Duration.ofSeconds(10)).untilAsserted(assertion)

    fun count(table: String): Int = jdbc.queryForObject("select count(*) from media.$table", Int::class.java)!!
}
