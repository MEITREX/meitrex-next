package de.unistuttgart.iste.meitrex.ai

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.ai.fake.FakeDocproc
import de.unistuttgart.iste.meitrex.ai.fake.FakeOpenAiServer
import de.unistuttgart.iste.meitrex.ai.ingestion.JobKind
import de.unistuttgart.iste.meitrex.ai.ingestion.JobQueue
import de.unistuttgart.iste.meitrex.ai.ingestion.JobWorker
import de.unistuttgart.iste.meitrex.ai.ingestion.Maintenance
import de.unistuttgart.iste.meitrex.ai.search.Embeddings
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.gamification.GamificationApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaFileInfo
import de.unistuttgart.iste.meitrex.contracts.programming.ProgrammingApi
import de.unistuttgart.iste.meitrex.contracts.quiz.QuizApi
import de.unistuttgart.iste.meitrex.contracts.skilllevel.SkillLevelApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.CompositeProgressInformation
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordProgressData
import de.unistuttgart.iste.meitrex.generated.dto.MediaType
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.TestPropertySource
import java.io.InputStream
import java.net.URI
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * A course with an open and a locked content, and another course the student is not in. Each content has one media record.
 * Background work only happens when a test calls [work].
 */
@ModuleTest
@TestPropertySource(properties = ["meitrex.ai.enabled=true"])
abstract class AiTest {
    @Autowired lateinit var api: GraphQlApi
    @Autowired lateinit var queue: JobQueue
    @Autowired lateinit var worker: JobWorker
    @Autowired lateinit var maintenance: Maintenance
    @Autowired lateinit var embeddings: Embeddings
    @Autowired lateinit var settings: SettingsService
    @Autowired lateinit var published: PublishedEvents
    @Autowired lateinit var jdbc: JdbcClient

    @MockkBean lateinit var contents: ContentApi
    @MockkBean lateinit var courses: CourseApi
    @MockkBean lateinit var media: MediaApi
    @MockkBean lateinit var programming: ProgrammingApi
    @MockkBean lateinit var gamification: GamificationApi
    @MockkBean lateinit var skillLevels: SkillLevelApi
    @MockkBean lateinit var users: UserApi
    @MockkBean lateinit var quizzes: QuizApi
    @MockkBean lateinit var storage: ObjectStorage

    val course: UUID = UUID.randomUUID()
    val otherCourse: UUID = UUID.randomUUID()
    val open = content(course, "Hashing")
    val locked = content(course, "Exam preparation")
    val foreign = content(otherCourse, "Other subject")
    val openRecord = record(open)
    val lockedRecord = record(locked)
    val foreignRecord = record(foreign)
    val student = userInCourse(course)
    val etags = mutableMapOf<UUID, String>()
    val files = ConcurrentHashMap<String, ByteArray>()
    var availableTo: (UUID) -> List<UUID> = { listOf(open.id) }

    val everyContent get() = listOf(open, locked, foreign)
    val everyRecord get() = listOf(openRecord, lockedRecord, foreignRecord)

    fun content(courseId: UUID, name: String): MediaContent {
        val id = UUID.randomUUID()
        val progress = UserProgressData(userId = UUID.randomUUID(), contentId = id, log = emptyList(), isLearned = false, isDueForReview = false)
        val metadata = ContentMetadata(name, ContentType.MEDIA, OffsetDateTime.now(), 0, UUID.randomUUID(), courseId, listOf("known-tag"))
        return MediaContent(id, metadata, progress, progress, true, true)
    }

    fun record(content: Content, type: MediaType = MediaType.DOCUMENT) = MediaRecord(
        id = UUID.randomUUID(), courseIds = listOf(content.metadata.courseId), name = "${content.metadata.name} slides", creatorId = UUID.randomUUID(), type = type,
        contentIds = listOf(content.id), uploadUrl = "", downloadUrl = "", internalUploadUrl = "", internalDownloadUrl = "", userProgressData = MediaRecordProgressData(false),
    )

    fun stub(records: List<MediaRecord> = everyRecord) {
        every { contents.contentsByIds(any()) } answers { firstArg<List<UUID>>().mapNotNull { id -> everyContent.find { it.id == id } } }
        every { contents.contentsByCourseId(any()) } answers { everyContent.filter { it.metadata.courseId == firstArg() } }
        every { contents.contentIdsAvailableTo(any(), any()) } answers {
            val inCourses = secondArg<List<UUID>>()
            availableTo(firstArg()).filter { id -> everyContent.single { it.id == id }.metadata.courseId in inCourses }
        }
        every { contents.skillsByCourseId(any()) } returns emptyList()
        every { contents.itemsByIds(any()) } returns emptyList()
        every { contents.progressOfChapter(any(), any()) } returns CompositeProgressInformation(50.0, 1, 2)
        every { courses.courseById(any()) } answers { val course = firstArg<UUID>(); mockk { every { id } returns course; every { title } returns "Algorithms" } }
        every { courses.membershipsOfUser(any(), any()) } returns emptyList()
        every { courses.chaptersByCourseId(any()) } answers {
            everyContent.filter { it.metadata.courseId == firstArg() }.mapIndexed { index, content ->
                mockk { every { id } returns content.metadata.chapterId; every { number } returns index + 1; every { title } returns "Part ${index + 1}" }
            }
        }
        every { media.mediaRecordsByIds(any()) } answers { firstArg<List<UUID>>().mapNotNull { id -> records.find { it.id == id } } }
        every { media.mediaRecordsByCourseId(any()) } answers { records.filter { firstArg() in it.courseIds } }
        every { media.mediaRecordIdsByContentIds(any()) } answers { firstArg<List<UUID>>().associateWith { id -> records.filter { id in it.contentIds }.map { it.id } } }
        every { media.contentIdsByMediaRecordIds(any()) } answers { firstArg<List<UUID>>().associateWith { id -> records.filter { it.id == id }.flatMap { it.contentIds } } }
        // the rule itself is tested in the media module
        every { media.recordIdsOpenTo(any(), any()) } answers {
            val user = firstArg<LoggedInUser>()
            val open = availableTo(user.id).toSet()
            records.filter { it.id in secondArg<Collection<UUID>>() }.filter { record ->
                record.creatorId == user.id || record.courseIds.any { user.hasAccessToCourse(it, UserRoleInCourse.TUTOR) } ||
                    record.courseIds.any { user.hasAccessToCourse(it) } && record.contentIds.any { it in open }
            }.map { it.id }.toSet()
        }
        every { media.fileInfo(any()) } answers { MediaFileInfo("slides.pdf", "application/pdf", 100, etags[firstArg()] ?: "v1") }
        every { media.internalDownloadUrl(any(), any()) } returns URI("http://storage/file")
        every { media.standardizedUploadUrl(any(), any()) } returns URI("http://storage/pdf")
        every { media.standardizedFileStored(any()) } returns Unit
        every { programming.visibleResult(any(), any()) } returns null
        every { gamification.playerTypes(any()) } returns emptySet()
        every { skillLevels.skillLevels(any(), any()) } returns emptyMap()
        every { storage.ensureBucket(any()) } returns Unit
        every { storage.put(any(), any(), any(), any(), any()) } answers { files[secondArg()] = thirdArg<InputStream>().readBytes() }
        every { storage.open(any(), any()) } answers { files.getValue(secondArg()).inputStream() }
        every { storage.delete(any(), any()) } answers { files.remove(secondArg<String>()) }
        every { storage.deleteAll(any(), any()) } answers { secondArg<Collection<String>>().forEach { files.remove(it) } }
        every { storage.downloadUrl(any(), any(), any(), any(), any()) } answers { URI("http://files/${secondArg<String>()}") }
    }

    @BeforeEach
    fun prepare() {
        openAi.reset()
        docproc.reset()
        stub()
    }

    @AfterEach
    fun forgetSettings() {
        // the table is emptied by ModuleTest, but the service keeps values for some seconds
        AiSettings.run { listOf(ENABLED, TUTOR, HINTS, VERIFY, TURNS_PER_DAY, HINTS_PER_DAY, TOKENS_PER_DAY, COURSE_TOKENS_PER_DAY, TOTAL_TOKENS_PER_DAY, CONCURRENT_ANSWERS, RETRIES_PER_DAY, INSTRUCTIONS) + MODELS.values }.forEach { settings.reset(it.key, null) }
        listOf(AiSettings.ENABLED, AiSettings.TUTOR, AiSettings.HINTS, AiSettings.CODE_FEEDBACK, AiSettings.COURSE_INSTRUCTIONS, AiSettings.COURSE_TOKENS_PER_DAY).forEach { setting ->
            listOf(course, otherCourse).forEach { settings.reset(setting.key, it) }
        }
    }

    /** Runs all queued jobs, also those that wait for their next attempt. */
    fun work() {
        do {
            jdbc.sql("update ai.job set run_after = now() where state = 'QUEUED'").update()
        } while (worker.runDue() > 0 && jdbc.sql("select count(*) from ai.job where state = 'QUEUED' and attempt = 0").query(Int::class.java).single() > 0)
        maintenance.deleteFiles()
    }

    /** As if a model had been called. */
    fun use(tokens: Int, courseId: UUID? = null, userId: UUID? = null) {
        jdbc.sql("insert into ai.usage (user_id, course_id, task, role, model, prompt_tokens, duration_ms, outcome) values (:user, :course, 'x', 'CHAT', 'm', :tokens, 1, 'OK')")
            .param("user", userId).param("course", courseId).param("tokens", tokens).update()
    }

    fun ingest(record: MediaRecord, vararg pages: String) {
        docproc.document(*pages)
        queue.enqueue(JobKind.MEDIA, record.id)
        worker.runDue()
    }

    fun jobState(subject: UUID, kind: JobKind = JobKind.MEDIA): String? =
        jdbc.sql("select state from ai.job where subject_id = :id and kind = :kind").param("id", subject).param("kind", kind.name).query(String::class.java).optional().orElse(null)

    companion object {
        // one pair for all tests, so that they share one application context
        val openAi = FakeOpenAiServer()
        val docproc = FakeDocproc()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            mapOf(
                "meitrex.ai.base-url" to openAi.baseUrl, "meitrex.ai.api-key" to "secret-key", "meitrex.ai.background" to "false", "meitrex.ai.reasoning.utility" to "none",
                "meitrex.ai.models.chat" to "chat", "meitrex.ai.models.embedding" to "embed-small", "meitrex.ai.models.vision" to "vision",
                "meitrex.ai.models.transcription" to "whisper", "meitrex.ai.models.utility" to "utility", "meitrex.ai.models.verifier" to "",
                "meitrex.ai.timeouts.turn" to "8s", "meitrex.docproc.url" to docproc.url, "meitrex.docproc.token" to "docproc-token",
            ).forEach { (key, value) -> registry.add(key) { value } }
        }
    }
}
