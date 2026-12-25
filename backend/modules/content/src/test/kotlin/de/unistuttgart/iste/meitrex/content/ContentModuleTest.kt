package de.unistuttgart.iste.meitrex.content

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.content.service.ProgressService
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentMetadataInput
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.ChapterPayload
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateContentMetadataInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaContentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateSkillInput
import de.unistuttgart.iste.meitrex.generated.dto.PaginationInfo
import de.unistuttgart.iste.meitrex.generated.dto.SkillType
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.test.context.TestPropertySource
import java.time.OffsetDateTime
import java.util.UUID

/** One course with two chapters, and another course whose data must stay out of reach. */
@ModuleTest
@Import(FakeCourseController::class)
@TestPropertySource(properties = ["spring.jpa.properties.hibernate.generate_statistics=true"])
abstract class ContentModuleTest {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    @Autowired
    lateinit var api: GraphQlApi

    @Autowired
    lateinit var contentApi: ContentApi

    @Autowired
    lateinit var progress: ProgressService

    @Autowired
    lateinit var published: PublishedEvents

    val courseId: UUID = UUID.randomUUID()
    val otherCourseId: UUID = UUID.randomUUID()
    val chapterId: UUID = UUID.randomUUID()
    val secondChapterId: UUID = UUID.randomUUID()
    val otherChapterId: UUID = UUID.randomUUID()

    val student: LoggedInUser = userInCourse(courseId)
    val tutor: LoggedInUser = userInCourse(courseId, UserRoleInCourse.TUTOR)
    val admin: LoggedInUser = userInCourse(courseId, UserRoleInCourse.ADMINISTRATOR)

    /** Every user but [admin] and [tutor] attends both courses. Tests may replace chapters. */
    lateinit var chapters: List<Chapter>

    @BeforeEach
    fun prepareCourses() {
        chapters = listOf(chapter(chapterId, courseId), chapter(secondChapterId, courseId), chapter(otherChapterId, otherCourseId))
        every { courses.membershipsOfUser(any(), any()) } answers {
            val role = listOf(admin, tutor).find { it.id == firstArg<UUID>() }?.courseMemberships?.single()?.role ?: UserRoleInCourse.STUDENT
            listOf(courseId, otherCourseId).map { CourseMembership(firstArg(), it, role, course(it)) }
        }
        every { courses.chaptersByIds(any()) } answers { firstArg<List<UUID>>().map { id -> chapters.first { it.id == id } } }
        every { courses.courseIdOfChapter(any()) } answers { chapters.first { it.id == firstArg<UUID>() }.course.id }
        every { courses.chaptersByCourseId(any()) } answers { chapters.filter { it.course.id == firstArg<UUID>() } }
    }

    fun course(id: UUID) = Course(
        id = id, title = "Course", description = "", startDate = OffsetDateTime.now(), endDate = OffsetDateTime.now(),
        published = true, numberOfCourseMemberships = 1, memberships = emptyList(),
        chapters = ChapterPayload(emptyList(), PaginationInfo(page = 0, size = 0, totalElements = 0, totalPages = 0, hasNext = false)),
    )

    fun chapter(id: UUID, courseId: UUID, startDate: OffsetDateTime = OffsetDateTime.now().minusDays(1)) =
        Chapter(id, "Chapter", "", 1, startDate, OffsetDateTime.now().plusDays(9), course = course(courseId))

    private fun metadata(name: String, type: ContentType, chapter: UUID, dueInDays: Long, rewardPoints: Int, tags: List<String>) =
        CreateContentMetadataInput(name, type, OffsetDateTime.now().plusDays(dueInDays).plusHours(1), rewardPoints, chapter, tags)

    fun media(name: String = "Media", chapter: UUID = chapterId, dueInDays: Long = 0, rewardPoints: Int = 1, tags: List<String> = emptyList()): UUID =
        contentApi.createMediaContent(
            courses.courseIdOfChapter(chapter),
            CreateMediaContentInput(metadata(name, ContentType.MEDIA, chapter, dueInDays, rewardPoints, tags)),
        ).id

    fun quiz(
        name: String = "Quiz",
        chapter: UUID = chapterId,
        type: ContentType = ContentType.QUIZ,
        interval: Int? = 1,
        skillTypes: List<SkillType> = listOf(SkillType.REMEMBER),
        dueInDays: Long = 0,
        skills: List<String> = listOf("Loops"),
    ): UUID = contentApi.createAssessment(
        courses.courseIdOfChapter(chapter),
        CreateAssessmentInput(
            metadata(name, type, chapter, dueInDays, 1, emptyList()),
            AssessmentMetadataInput(skillPoints = 3, skillTypes = skillTypes, initialLearningInterval = interval),
            skills.map { item(it) },
        ),
    ).id

    fun item(skill: String) = CreateItemInput(listOf(CreateSkillInput(skill, "Programming")), listOf(BloomLevel.APPLY))

    fun succeed(contentId: UUID, user: LoggedInUser = student) = progress.record(ContentProgressedEvent(user.id, contentId, true, 1.0))

    fun section(chapter: UUID = chapterId, name: String = "Section"): UUID =
        query("""mutation { createSection(input: { chapterId: "$chapter", name: "$name" }) { id } }""", admin)
            .path("createSection.id").entity(UUID::class.java).get()

    fun stage(section: UUID, required: List<UUID> = emptyList(), optional: List<UUID> = emptyList()): UUID = query(
        """mutation { mutateSection(sectionId: "$section") {
             createStage(input: { requiredContents: ${required.gql()}, optionalContents: ${optional.gql()} }) { id } } }""",
        admin,
    ).path("mutateSection.createStage.id").entity(UUID::class.java).get()

    fun List<UUID>.gql() = joinToString(prefix = "[", postfix = "]") { "\"$it\"" }

    fun query(document: String, user: LoggedInUser = student): GraphQlTester.Response = api.asUser(user).document(document).execute()

    fun GraphQlTester.Response.uuids(path: String): List<UUID> = path(path).entityList(UUID::class.java).get()

    fun GraphQlTester.Response.fails(exception: String) {
        errors().satisfy { errors -> assertThat(errors.map { it.extensions["exception"] }).isNotEmpty().containsOnly(exception) }
    }
}
