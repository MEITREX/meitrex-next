package de.unistuttgart.iste.meitrex.reward

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DomainEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.contracts.reward.LearningProgressApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.RewardChangeReason
import de.unistuttgart.iste.meitrex.generated.dto.Settings
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.membership
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Controller
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Stands in for the course module, to reach the fields this module adds to a course. */
@Controller
class CoursesController(private val courses: CourseApi) {
    @QueryMapping
    fun coursesByIds(@Argument ids: List<UUID>): List<Course> = courses.coursesByIds(ids)
}

@ModuleTest
@Import(CoursesController::class)
class RewardModuleTest(
    @Autowired val service: RewardService,
    @Autowired val daily: DailyCalculation,
    @Autowired val events: DomainEvents,
    @Autowired val api: GraphQlApi,
    @Autowired val settings: SettingsService,
    @Autowired val jdbc: JdbcTemplate,
) {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    @MockkBean
    lateinit var contents: ContentApi

    @MockkBean
    lateinit var progress: LearningProgressApi

    private val sequence = AtomicLong()
    private val course = UUID.randomUUID()
    private val user = UUID.randomUUID()
    private val quiz = UUID.randomUUID()
    private val video = UUID.randomUUID()
    private val chapter = UUID.randomUUID()
    private val stored = mutableMapOf<UUID, List<UserProgressData>>()
    private val choices = mutableMapOf<UUID, Gamification>()
    private var courseEnd = OffsetDateTime.now().plusDays(10)

    @BeforeEach
    fun courseWithTwoContents() {
        every { contents.contentsByCourseId(any()) } returns listOf(content(quiz, 30, 1), content(video, 10, -5))
        every { progress.progressInCourse(any(), any()) } answers { stored }
        every { users.settings(any()) } answers {
            firstArg<List<UUID>>().map { Settings(choices[it] ?: Gamification.ADAPTIVE_GAMIFICATION_ENABLED, null) }
        }
        every { courses.chaptersByCourseId(any()) } returns listOf(mockk { every { id } returns chapter })
        every { courses.courseById(any()) } answers { course(firstArg()) }
        every { courses.coursesByIds(any()) } answers { firstArg<List<UUID>>().map { course(it) } }
        every { courses.membershipsInCourse(any()) } returns listOf(member(user))
    }

    private fun course(id: UUID) = Course(id, "t", "d", OffsetDateTime.now().minusDays(50), courseEnd, true, null, null, 0, mockk(), emptyList())

    private fun content(id: UUID, points: Int, daysOverdue: Long) = mockk<Content> {
        every { this@mockk.id } returns id
        every { metadata } returns mockk {
            every { suggestedDate } returns OffsetDateTime.now().minusDays(daysOverdue)
            every { rewardPoints } returns points
        }
    }

    private fun learned(content: UUID, vararg daysAgo: Long, due: Boolean = false) = UserProgressData(
        user, content, daysAgo.map { ProgressLogItem(OffsetDateTime.now().minusDays(it), true, 1.0, 0, null) },
        1, OffsetDateTime.now().minusDays(if (due) 0 else -1), OffsetDateTime.now(), isLearned = true, isDueForReview = due,
    )

    private fun progressed(content: UUID, attempt: Int = 1, user: UUID = this.user) = UserProgressUpdatedEvent(
        sequence.incrementAndGet(), user, content, chapter, course, attempt, true, 1.0, 0, null, emptyList(), null,
    )

    private fun publishAndWait(vararg all: DomainEvent) {
        all.forEach { events.publish(it) }
        await().atMost(Duration.ofSeconds(10)).untilAsserted { assertThat(count("platform.event_publication")).isZero() }
    }

    private fun count(table: String) = jdbc.queryForObject("select count(*) from $table", Int::class.java)!!

    private fun store(user: UUID, power: Int, course: UUID = this.course) = jdbc.update(
        "insert into reward.reward_scores values (?, ?, 100, 100, 0, 0, 0, ?, '{}')", course, user, power,
    )

    private fun member(id: UUID, role: UserRoleInCourse = UserRoleInCourse.STUDENT) = mockk<CourseMembership> {
        every { userId } returns id
        every { this@mockk.role } returns role
    }

    private fun GraphQlTester.Response.errorName() = run {
        var name: Any? = null
        errors().satisfy { name = it.single().extensions["exception"] }
        name
    }

    @Test
    fun `new users start with full scores, minus what is overdue`() {
        api.asUser(userInCourse(course, id = user))
            .document("{ userCourseRewardScores(courseId: \"$course\") { health { value log { reason } } fitness { value } growth { value percentage } power { value } } }")
            .execute()
            .path("userCourseRewardScores.health.value").entity(Int::class.java).isEqualTo(99)
            .path("userCourseRewardScores.health.log").entityList(Any::class.java).hasSize(0)
            .path("userCourseRewardScores.fitness.value").entity(Int::class.java).isEqualTo(100)
            .path("userCourseRewardScores.power.value").entity(Int::class.java).isEqualTo(0)
    }

    @Test
    fun `working on a content changes the scores once, however often the event comes`() {
        service.scoresOf(user, course)
        stored[user] = listOf(learned(quiz, 0))
        val event = progressed(quiz)
        publishAndWait(event, event)
        publishAndWait(event)

        val scores = service.scoresOf(user, course)
        assertThat(scores.health.value).isEqualTo(100)
        assertThat(scores.growth.value).isEqualTo(30)
        assertThat(scores.growth.percentage).isEqualTo(0.75)
        assertThat(scores.power.value).isEqualTo(36)
        assertThat(scores.health.log.single().associatedContentIds).containsExactly(quiz)
        assertThat(scores.growth.log.single().difference).isEqualTo(30)
        assertThat(scores.power.log.single().reason).isEqualTo(RewardChangeReason.COMPOSITE_VALUE)
        assertThat(scores.fitness.log).isEmpty()
    }

    @Test
    fun `a slow event does not bring back older scores`() {
        service.scoresOf(user, course)
        stored[user] = listOf(learned(quiz, 0))
        val firstHasRead = CountDownLatch(1)
        every { progress.progressInCourse(any(), any()) } answers {
            val current = stored.toMap()
            if (firstHasRead.count > 0) {
                firstHasRead.countDown()
                Thread.sleep(500) // the second event would overtake the first here
            }
            current
        }
        events.publish(progressed(quiz))
        assertThat(firstHasRead.await(10, TimeUnit.SECONDS)).isTrue()
        stored[user] = listOf(learned(quiz, 0), learned(video, 0))
        publishAndWait(progressed(video))

        val growth = service.scoresOf(user, course).growth
        assertThat(growth.value).isEqualTo(40)
        assertThat(growth.percentage).isEqualTo(1.0)
        assertThat(growth.log.map { it.newValue }).containsExactly(40, 30)
    }

    @Test
    fun `scores that are asked for by many at once are created once`() {
        val results = Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            List(8) { pool.submit<Int> { service.scoresOf(user, course).health.value } }.map { it.get() }
        }
        assertThat(results).containsOnly(99)
        assertThat(count("reward.reward_scores")).isEqualTo(1)
    }

    @Test
    fun `fitness lost over night comes back with the repetition`() {
        stored[user] = listOf(learned(quiz, 3, due = true), learned(video, 1))
        service.scoresOf(user, course)
        jdbc.update("update reward.reward_scores set fitness = 60")
        daily.run()
        assertThat(service.scoresOf(user, course).fitness.value).isEqualTo(59)

        // progress is stored before the event arrives: nothing is due any more
        stored[user] = listOf(learned(quiz, 0, 3), learned(video, 1))
        publishAndWait(progressed(quiz, attempt = 2))
        val fitness = service.scoresOf(user, course).fitness
        assertThat(fitness.value).isEqualTo(100)
        assertThat(fitness.log.map { it.reason })
            .containsExactly(RewardChangeReason.CONTENT_REVIEWED, RewardChangeReason.CONTENT_DUE_FOR_REPETITION)
    }

    @Test
    fun `the daily calculation runs once a day and spares courses that have ended`() {
        service.scoresOf(user, course)
        repeat(3) { daily.run() }
        assertThat(service.scoresOf(user, course).health.value).isEqualTo(98)

        val ended = UUID.randomUUID()
        courseEnd = OffsetDateTime.now().minusDays(1)
        service.scoresOf(user, ended)
        daily.run()
        assertThat(service.scoresOf(user, ended).health.value).isEqualTo(99)
    }

    @Test
    fun `the scoreboard ranks members and can be switched off`() {
        val (first, second, gone) = List(3) { UUID.randomUUID() }
        store(second, 10)
        store(first, 30)
        store(gone, 50)
        every { courses.membershipsInCourse(course) } returns listOf(member(first), member(second))
        val student = api.asUser(userInCourse(course))
        val document = "{ scoreboard(courseId: \"$course\") { userId powerScore } }"
        student.document(document).execute().path("scoreboard[*].powerScore").entityList(Int::class.java).containsExactly(30, 10)
        settings.set(SCOREBOARD_ENABLED.key, false, course)
        student.document(document).execute().path("scoreboard").entityList(Any::class.java).hasSize(0)
        assertThat(api.asUser(testUser()).document(document).execute().errorName()).isEqualTo("NoAccessToCourseException")
    }

    @Test
    fun `those who teach are on the scoreboard only if they have power`() {
        val (idleStudent, idleTutor, learningTutor, idleAdmin) = List(4) { UUID.randomUUID() }
        listOf(idleStudent, idleTutor, idleAdmin).forEach { store(it, 0) }
        store(learningTutor, 5)
        every { courses.membershipsInCourse(course) } returns listOf(
            member(idleStudent), member(idleTutor, UserRoleInCourse.TUTOR), member(learningTutor, UserRoleInCourse.TUTOR),
            member(idleAdmin, UserRoleInCourse.ADMINISTRATOR),
        )
        api.asUser(userInCourse(course)).document("{ scoreboard(courseId: \"$course\") { userId } }").execute()
            .path("scoreboard[*].userId").entityList(UUID::class.java).containsExactly(learningTutor, idleStudent)
    }

    @Test
    fun `the scoreboard leaves out who has opted out of gamification`() {
        val (open, shy) = List(2) { UUID.randomUUID() }
        store(shy, 30)
        store(open, 10)
        every { courses.membershipsInCourse(course) } returns listOf(member(open), member(shy))
        choices[open] = Gamification.GAMIFICATION_ENABLED
        choices[shy] = Gamification.ALL_GAMIFICATION_DISABLED
        for (viewer in listOf(open, shy)) { // also for themselves, as on the leaderboards
            api.asUser(userInCourse(course, id = viewer)).document("{ scoreboard(courseId: \"$course\") { userId } }").execute()
                .path("scoreboard[*].userId").entityList(UUID::class.java).containsExactly(open)
        }
    }

    @Test
    fun `while the scores are switched off nothing is shown or calculated, and nothing is lost`() {
        stored[user] = listOf(learned(quiz, 0))
        publishAndWait(progressed(quiz))
        val before = service.scoresOf(user, course)
        every { courses.membershipsInCourse(course) } returns listOf(member(user))
        settings.set(REWARDS_ENABLED.key, false, course)

        val admin = api.asUser(userInCourse(course, UserRoleInCourse.ADMINISTRATOR, id = user))
        listOf(
            "{ userCourseRewardScores(courseId: \"$course\") { health { value } } }",
            "{ courseRewardScoresForUser(courseId: \"$course\", userId: \"$user\") { health { value } } }",
            "{ coursesByIds(ids: [\"$course\"]) { rewardScores { health { value } } } }",
        ).forEach { document ->
            admin.document(document).execute().errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("FEATURE_DISABLED") }
        }
        admin.document("{ scoreboard(courseId: \"$course\") { userId } }").execute().path("scoreboard").entityList(Any::class.java).hasSize(0)
        stored[user] = listOf(learned(quiz, 0), learned(video, 0))
        publishAndWait(progressed(video))
        daily.run()
        assertThat(service.scoresOf(user, course)).isEqualTo(before)

        settings.reset(REWARDS_ENABLED.key, course)
        publishAndWait(progressed(video, attempt = 2))
        assertThat(service.scoresOf(user, course).growth.value).isEqualTo(40)
    }

    @Test
    fun `only administrators see the scores of others`() {
        val document = "{ courseRewardScoresForUser(courseId: \"$course\", userId: \"$user\") { health { value } } }"
        for (role in listOf(UserRoleInCourse.STUDENT, UserRoleInCourse.TUTOR)) {
            assertThat(api.asUser(userInCourse(course, role)).document(document).execute().errorName()).isEqualTo("NoAccessToCourseException")
        }
        api.asUser(userInCourse(course, UserRoleInCourse.ADMINISTRATOR)).document(document).execute().path("courseRewardScoresForUser.health.value").entity(Int::class.java).isEqualTo(99)
    }

    @Test
    fun `a list of courses gives scores where the user has access`() {
        val (mine, alsoMine, foreign) = List(3) { UUID.randomUUID() }
        every { courses.membershipsInCourse(any()) } returns emptyList()
        val member: LoggedInUser = testUser(user, membership(mine), membership(alsoMine))
        val response = api.asUser(member)
            .document("{ coursesByIds(ids: [\"$mine\", \"$alsoMine\"]) { rewardScores { health { value } } scoreboard { powerScore } } }").execute()
        response.path("coursesByIds[*].rewardScores.health.value").entityList(Int::class.java).containsExactly(99, 99)
        assertThat(api.asUser(member).document("{ coursesByIds(ids: [\"$foreign\"]) { rewardScores { health { value } } } }").execute().errorName())
            .isEqualTo("NoAccessToCourseException")
        assertThat(count("reward.reward_scores")).isEqualTo(2)
    }

    @Test
    fun `deleting a course deletes its scores`() {
        stored[user] = listOf(learned(quiz, 0))
        publishAndWait(progressed(quiz))
        store(user, 5, UUID.randomUUID())
        publishAndWait(CourseChangeEvent(course, CrudOperation.UPDATE))
        assertThat(count("reward.reward_scores")).isEqualTo(2)
        publishAndWait(CourseChangeEvent(course, CrudOperation.DELETE), CourseChangeEvent(course, CrudOperation.DELETE))
        assertThat(count("reward.reward_scores")).isEqualTo(1)
        assertThat(count("reward.reward_log")).isZero()
    }

    @Test
    fun `an answer that arrives after the deletion of the course brings nothing back`() {
        every { courses.chaptersByCourseId(course) } returns emptyList()
        publishAndWait(CourseChangeEvent(course, CrudOperation.DELETE))
        publishAndWait(progressed(quiz))
        assertThat(count("reward.reward_scores")).isZero()

        every { courses.courseById(course) } throws MeitrexNotFoundException("Course", course)
        assertThatThrownBy { service.scoresOf(user, course) }.isInstanceOf(MeitrexNotFoundException::class.java)
        assertThat(count("reward.reward_scores")).isZero()
    }

    @Test
    fun `a deleted content is forgotten, what users reached with it is not`() {
        stored[user] = listOf(learned(quiz, 3, due = true), learned(video, 0))
        publishAndWait(progressed(quiz), progressed(video))
        jdbc.update("update reward.reward_scores set fitness = 60")
        daily.run()
        assertThat(jdbc.queryForObject("select due_for_repetition[1] from reward.reward_scores", UUID::class.java)).isEqualTo(quiz)
        val before = service.scoresOf(user, course)

        every { contents.contentsByCourseId(any()) } returns listOf(content(video, 10, -5))
        publishAndWait(ContentChangeEvent(listOf(video), CrudOperation.UPDATE))
        repeat(2) { publishAndWait(ContentChangeEvent(listOf(quiz, UUID.randomUUID()), CrudOperation.DELETE)) }
        publishAndWait(progressed(quiz, attempt = 2))

        val after = service.scoresOf(user, course)
        assertThat(after.growth.value).isEqualTo(before.growth.value).isEqualTo(40)
        assertThat(after.fitness.log.map { it.newValue }).isEqualTo(before.fitness.log.map { it.newValue })
        assertThat(after.fitness.log.first().associatedContentIds).isEmpty()
        assertThat(count("reward.reward_log where '$quiz' = any(content_ids)")).isZero()
        assertThat(count("reward.reward_scores where cardinality(due_for_repetition) > 0")).isZero()
    }

    @Test
    fun `deletes the scores of a user, in one course or everywhere`() {
        val (other, elsewhere) = List(2) { UUID.randomUUID() }
        stored[user] = listOf(learned(quiz, 0))
        publishAndWait(progressed(quiz))
        store(user, 5, elsewhere)
        store(other, 5)
        assertThat(count("reward.reward_log")).isPositive()

        publishAndWait(UserDataDeletionEvent(user, course))
        assertThat(count("reward.reward_scores")).describedAs("is a member again").isEqualTo(3)

        every { courses.membershipsInCourse(course) } returns listOf(member(other))
        repeat(2) { publishAndWait(UserDataDeletionEvent(user, course)) }
        assertThat(jdbc.queryForList("select course_id from reward.reward_scores where user_id = ?", UUID::class.java, user)).containsExactly(elsewhere)
        assertThat(count("reward.reward_log")).isZero()

        // looking must not bring them back
        val document = "{ courseRewardScoresForUser(courseId: \"$course\", userId: \"$user\") { health { value } } }"
        val answer = api.asUser(userInCourse(course, UserRoleInCourse.ADMINISTRATOR)).document(document).execute()
        assertThat(answer.errorName()).isEqualTo("MeitrexNotFoundException")

        repeat(2) { publishAndWait(UserDataDeletionEvent(user, null)) }
        assertThat(jdbc.queryForList("select user_id from reward.reward_scores", UUID::class.java)).containsExactly(other)
    }
}
