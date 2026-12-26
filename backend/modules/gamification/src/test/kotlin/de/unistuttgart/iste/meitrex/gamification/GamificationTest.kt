package de.unistuttgart.iste.meitrex.gamification

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.DomainEvent
import de.unistuttgart.iste.meitrex.contracts.event.ItemResponse
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.contracts.gamification.UserContentApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.contracts.skilllevel.SkillLevelApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.ChapterPayload
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.PaginationInfo
import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.PublicUserInfo
import de.unistuttgart.iste.meitrex.generated.dto.QuizAssessment
import de.unistuttgart.iste.meitrex.generated.dto.Settings
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.Setting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.OffsetDateTime
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** One student in one course, with the other modules mocked. */
abstract class GamificationTest {
    @MockkBean
    lateinit var courseApi: CourseApi

    @MockkBean
    lateinit var userApi: UserApi

    @MockkBean
    lateinit var contentApi: ContentApi

    @MockkBean
    lateinit var userContentApi: UserContentApi

    @MockkBean
    lateinit var mediaApi: MediaApi

    @MockkBean
    lateinit var skillLevelApi: SkillLevelApi

    @MockkBean
    lateinit var aiApi: AiApi

    @Autowired
    lateinit var api: GraphQlApi

    @Autowired
    lateinit var events: DomainEvents

    @Autowired
    lateinit var published: PublishedEvents

    @Autowired
    lateinit var settings: SettingsService

    @Autowired
    lateinit var jdbc: JdbcTemplate

    val courseId: UUID = UUID.randomUUID()
    val chapterId: UUID = UUID.randomUUID()
    val student: LoggedInUser = userInCourse(courseId)
    val choices = mutableMapOf<UUID, Gamification>()
    val members = mutableListOf(student.id)
    var contents = emptyList<Content>()

    /** Which contents a media record belongs to. */
    val mediaLinks = mutableMapOf<UUID, List<UUID>>()
    private val changed = mutableSetOf<Setting<*>>()
    private val sequence = AtomicLong()

    @BeforeEach
    fun otherModules() {
        every { aiApi.enabled } returns true
        every { userApi.settings(any()) } answers { firstArg<List<UUID>>().map { Settings(choices[it]) } }
        every { userApi.publicUserInfos(any()) } answers { firstArg<List<UUID>>().map { PublicUserInfo(it, "user", "nick-${it.toString().take(4)}") } }
        every { courseApi.membershipsOfUser(any(), any()) } answers {
            if (firstArg<UUID>() in members) listOf(member(firstArg())) else emptyList()
        }
        every { courseApi.membershipsInCourse(courseId) } answers { members.map { member(it) } }
        every { courseApi.membersAmong(any(), any()) } answers {
            if (courseId in secondArg<Collection<UUID>>()) firstArg<Collection<UUID>>().filter { it in members }.toSet() else emptySet()
        }
        every { courseApi.courseById(courseId) } returns course(courseId)
        every { courseApi.chaptersByCourseId(courseId) } returns listOf(chapter(UUID.randomUUID(), 2), chapter(chapterId, 1))
        every { contentApi.contentsByIds(any()) } answers { contents.filter { it.id in firstArg<List<UUID>>() } }
        every { mediaApi.contentIdsByMediaRecordIds(any()) } answers { mediaLinks.filterKeys { it in firstArg<List<UUID>>() } }
        every { userContentApi.contentsOfCourse(courseId, any()) } answers { contents }
        every { userContentApi.sectionsOfCourse(courseId, any()) } returns emptyList()
        every { skillLevelApi.skillLevels(any(), any()) } returns emptyMap()
    }

    /** The settings are cached, so emptying the table is not enough. */
    @AfterEach
    fun resetSettings() = changed.forEach { setting ->
        settings.reset(setting.key, null)
        if (setting.overridableInCourse) settings.reset(setting.key, courseId)
    }

    fun set(setting: Setting<*>, value: Any, course: UUID? = null) {
        settings.set(setting.key, value, course)
        changed += setting
    }

    fun switchOff(feature: Feature, course: UUID? = null) = set(feature.switch, false, course)

    /** Publishes and waits until every listener is done. */
    fun publish(vararg published: DomainEvent) {
        published.forEach { events.publish(it) }
        await().pollInterval(Duration.ofMillis(20)).atMost(Duration.ofSeconds(20)).until {
            jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java) == 0
        }
    }

    /** Runs [check] with a time zone behind, at and ahead of UTC, whatever the machine is set to. */
    fun inEveryZone(check: () -> Unit) {
        val original = TimeZone.getDefault()
        try {
            for (zone in listOf("Pacific/Kiritimati", "Etc/UTC", "Pacific/Marquesas")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                check()
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    /** The tester's own mapper cannot create Kotlin classes. */
    final inline fun <reified T : Any> GraphQlTester.Path.listOf(): List<T> =
        entityList(Map::class.java).get().map { jacksonObjectMapper().convertValue(it, T::class.java) }

    fun run(document: String, user: LoggedInUser = student): GraphQlTester.Response = api.asUser(user).document(document).execute()

    fun assertFails(document: String, exception: String, user: LoggedInUser = student) {
        run(document, user).errors().satisfy { assertThat(it.single().extensions["exception"]).isEqualTo(exception) }
    }

    fun assertFailsWithCode(document: String, code: String, user: LoggedInUser = student) {
        run(document, user).errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo(code) }
    }

    fun xp(user: LoggedInUser = student): Int = run("""{ getUser(userID: "${user.id}") { xpValue } }""", user).path("getUser[0].xpValue").entity(Int::class.java).get()

    fun coins(user: LoggedInUser = student): Int =
        run("{ inventoryForUser { unspentPoints } }", user).path("inventoryForUser.unspentPoints").entity(Int::class.java).get()

    fun giveCoins(amount: Int, user: LoggedInUser = student) {
        // changes nothing but creates the player
        run("""mutation { unequipItem(itemId: "${UUID.randomUUID()}") { userId } }""", user).errors().verify()
        jdbc.update("update gamification.player set coins = ? where user_id = ?", amount, user.id)
    }

    fun progress(content: Content, correctness: Double = 1.0, success: Boolean = true, responses: Int = 0, user: LoggedInUser = student, attempt: Int = 1, wasDue: Boolean = false) =
        UserProgressUpdatedEvent(
            sequence.incrementAndGet(), user.id, content.id, chapterId, courseId, attempt, success, correctness, 0, null,
            List(responses) { ItemResponse(UUID.randomUUID(), correctness.toFloat(), emptyList(), emptyList()) }, null, wasDue,
        )

    fun quiz(
        name: String = "Quiz",
        type: ContentType = ContentType.QUIZ,
        required: Boolean = true,
        available: Boolean = true,
        log: List<ProgressLogItem> = emptyList(),
        items: List<Item> = emptyList(),
        nextLearnDate: OffsetDateTime? = null,
    ): QuizAssessment {
        val id = UUID.randomUUID()
        val data = UserProgressData(student.id, id, log, nextLearnDate = nextLearnDate, lastLearnDate = log.lastOrNull()?.timestamp, isLearned = log.any { it.success }, isDueForReview = false)
        return QuizAssessment(mockk<AssessmentMetadata>(), id, metadata(name, type), data, data, items, available, required)
    }

    fun video(name: String = "Video", learned: Boolean = false, required: Boolean = true): MediaContent {
        val id = UUID.randomUUID()
        val data = UserProgressData(student.id, id, emptyList(), isLearned = learned, isDueForReview = false)
        return MediaContent(id, metadata(name, ContentType.MEDIA), data, data, true, required)
    }

    /** The id of a file that belongs to a content of the course. */
    fun file(): UUID {
        val content = video()
        contents += content
        return UUID.randomUUID().also { mediaLinks[it] = listOf(content.id) }
    }

    fun attempt(success: Boolean, correctness: Double = if (success) 1.0 else 0.0, at: OffsetDateTime = OffsetDateTime.now()) =
        ProgressLogItem(at, success, correctness, 0, null)

    private fun metadata(name: String, type: ContentType) =
        ContentMetadata(name, type, OffsetDateTime.now().minusDays(1), 0, chapterId, courseId, emptyList())

    fun course(id: UUID) = Course(
        id, "Databases", "", OffsetDateTime.now().minusDays(30), OffsetDateTime.now().plusDays(30), true,
        numberOfCourseMemberships = 1, chapters = ChapterPayload(emptyList(), PaginationInfo(0, 0, 0, 0, false)), memberships = emptyList(),
    )

    private fun chapter(id: UUID, number: Int) =
        Chapter(id, "Chapter $number", "", number, OffsetDateTime.now(), OffsetDateTime.now(), course = course(courseId))

    private fun member(userId: UUID) = CourseMembership(userId, courseId, UserRoleInCourse.STUDENT, course(courseId))
}
