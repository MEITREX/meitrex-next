package de.unistuttgart.iste.meitrex.course

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.user.FoundUser
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.UserAttribute
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembershipInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateChapterInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateCourseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.course.service.ChapterService
import de.unistuttgart.iste.meitrex.course.service.CourseQueries
import de.unistuttgart.iste.meitrex.course.service.CourseService
import de.unistuttgart.iste.meitrex.course.service.MembershipService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.testUser
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

@ModuleTest
abstract class CourseTestBase {
    @MockkBean
    lateinit var users: UserApi

    @Autowired
    lateinit var api: GraphQlApi

    @Autowired
    lateinit var published: PublishedEvents

    @Autowired
    lateinit var courses: CourseService

    @Autowired
    lateinit var chapters: ChapterService

    @Autowired
    lateinit var members: MembershipService

    @Autowired
    lateinit var queries: CourseQueries

    @Autowired
    lateinit var jdbc: JdbcTemplate

    /** Names of users; besides them, every id has an account that is not in [missing]. */
    val accounts = mutableMapOf<String, UUID>()
    val missing = mutableSetOf<UUID>()

    @BeforeEach
    fun usersExist() {
        every { users.findUsers(any()) } answers {
            firstArg<Collection<String>>().mapNotNull { entry ->
                val id = accounts[entry] ?: runCatching { UUID.fromString(entry) }.getOrNull()?.takeIf { it !in missing }
                id?.let { entry to FoundUser(it, if ('@' in entry) UserAttribute.EMAIL_ADDRESS else UserAttribute.USER_NAME) }
            }.toMap()
        }
    }

    val now: OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS)
    val lecturer: UUID = UUID.randomUUID()

    fun course(
        title: String = "Course",
        published: Boolean = true,
        start: OffsetDateTime = now.minusDays(10),
        end: OffsetDateTime = now.plusDays(10),
        description: String = "",
    ): Course = courses.create(CreateCourseInput(title, description, start, end, published), lecturer)

    fun chapterInput(courseId: UUID, title: String = "Chapter", number: Int = 1) =
        CreateChapterInput(title, "", number, now.minusDays(5), now.plusDays(5), courseId = courseId)

    fun chapter(courseId: UUID, title: String = "Chapter", number: Int = 1) = chapters.create(chapterInput(courseId, title, number))

    fun addMember(courseId: UUID, role: UserRoleInCourse = UserRoleInCourse.STUDENT): UUID =
        UUID.randomUUID().also { members.create(CourseMembershipInput(it, courseId, role)) }

    /** The user as the sign-in path builds them, from the stored memberships. */
    fun signedIn(id: UUID, vararg roles: LoggedInUser.RealmRole): LoggedInUser {
        val memberships = queries.membershipsOfUser(id).map {
            LoggedInUser.CourseMembership(it.courseId, it.role, it.course.published, it.course.startDate, it.course.endDate)
        }
        return testUser(id, *memberships.toTypedArray(), realmRoles = roles.toSet())
    }

    fun GraphQlTester.Response.assertError(exception: String) {
        errors().satisfy { errors -> assertThat(errors.map { it.extensions["exception"] }).containsExactly(exception) }
    }

    fun count(table: String): Int = jdbc.queryForObject("select count(*) from course.$table", Int::class.java)!!
}
