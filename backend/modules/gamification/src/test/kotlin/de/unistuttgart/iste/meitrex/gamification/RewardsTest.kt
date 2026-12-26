package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.event.AchievementCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AskedTutorAQuestionEvent
import de.unistuttgart.iste.meitrex.contracts.event.ChapterCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivity
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivityEvent
import de.unistuttgart.iste.meitrex.contracts.event.ItemResponse
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordInfoEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordWorkedOnEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaType
import de.unistuttgart.iste.meitrex.contracts.event.StageCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.SubmissionCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.TutorCategory
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/** What users get for what they do in other modules. */
@ModuleTest
class RewardsTest(@Autowired val quests: QuestService) : GamificationTest() {
    data class Achievement(val name: String, val completed: Boolean, val completedCount: Int?, val requiredCount: Int?, val adaptive: Boolean)

    private val fields = "{ name completed completedCount requiredCount adaptive description trackingStartTime trackingEndTime }"

    private fun achievements(): Map<String, Achievement> = run("""{ achievementsByCourseId(courseId: "$courseId") $fields }""")
        .path("achievementsByCourseId").listOf<Achievement>().associateBy { it.name }

    @Test
    fun `each kind of content has its reward`() {
        val quiz = quiz()
        val cards = quiz(type = ContentType.FLASHCARDS)
        val submission = quiz(type = ContentType.SUBMISSION)
        val assignment = quiz(type = ContentType.ASSIGNMENT)
        contents = listOf(quiz, cards, submission, assignment)
        publish(progress(quiz, responses = 10))
        assertThat(xp()).isEqualTo(20)
        publish(progress(quiz, correctness = 0.5, success = false, responses = 10))
        assertThat(xp()).isEqualTo(20)
        publish(progress(quiz, responses = 10))
        assertThat(xp()).describedAs("again on the same day").isEqualTo(20)
        publish(progress(cards, responses = 5))
        assertThat(xp()).isEqualTo(30)
        publish(progress(cards, responses = 5).let { event -> event.copy(responses = event.responses.map { it.copy(wasDue = false) }) })
        assertThat(xp()).describedAs("cards that were not due").isEqualTo(30)
        publish(progress(submission, responses = 2), progress(submission, correctness = 0.4, responses = 3))
        assertThat(xp()).isEqualTo(90)
        publish(progress(assignment, success = false))
        assertThat(xp()).isEqualTo(90)
        publish(progress(assignment), progress(assignment))
        assertThat(xp()).isEqualTo(170)
    }

    @Test
    fun `a repeated event counts once`() {
        contents = listOf(quiz())
        val quiz = progress(contents.single(), responses = 10)
        val post = ForumActivityEvent(student.id, UUID.randomUUID(), courseId, ForumActivity.QUESTION)
        val answer = ForumActivityEvent(student.id, UUID.randomUUID(), courseId, ForumActivity.ANSWER)
        val question = AskedTutorAQuestionEvent(student.id, courseId, TutorCategory.LECTURE)
        val stage = StageCompletedEvent(courseId, chapterId, UUID.randomUUID(), student.id)
        val chapter = ChapterCompletedEvent(courseId, UUID.randomUUID(), student.id)
        val course = CourseCompletedEvent(courseId, student.id)
        val all = arrayOf(quiz, post, answer, question, stage, chapter, course)
        publish(*all)
        publish(*all)
        assertThat(xp()).isEqualTo(20 + 20 + 20 + 200 + 500)
        assertThat(achievements()["Forum Answer"]!!.completedCount).isEqualTo(1)
        assertThat(achievements()["Curious"]!!.completedCount).isEqualTo(1)
        assertThat(jdbc.queryForObject("select score from gamification.leaderboard_score where period = 'WEEKLY'", Double::class.java)).isEqualTo(100.0)
    }

    @Test
    fun `different events of the same kind all count`() {
        repeat(2) { publish(ForumActivityEvent(student.id, courseId, courseId, ForumActivity.THREAD)) }
        publish(ForumActivityEvent(student.id, courseId, courseId, ForumActivity.ANSWER_ACCEPTED))
        assertThat(xp()).isEqualTo(20 + 20 + 80)
    }

    @Test
    fun `a passed quiz counts again when it is due`() {
        contents = listOf(quiz())
        publish(progress(contents.single(), correctness = 0.4, success = false, responses = 10))
        assertThat(xp()).isZero()
        repeat(3) { publish(progress(contents.single(), correctness = 0.4, responses = 10)) }
        assertThat(xp()).describedAs("the first success").isEqualTo(20)
        publish(progress(contents.single(), correctness = 0.4, responses = 10, wasDue = true))
        assertThat(xp()).isEqualTo(20 + 20)
    }

    @Test
    fun `a better result in the same quiz counts for the goals it did not reach before`() {
        contents = listOf(quiz())
        publish(progress(contents.single(), correctness = 0.6))
        publish(progress(contents.single(), correctness = 0.7))
        assertThat(jdbc.queryForObject("select counts::text from gamification.achievement_progress where achievement = 'quizzer'", String::class.java)).isEqualTo("{0,1}")
        assertThat(achievements()["Quiz Master"]!!.completedCount).isZero()
        repeat(2) { publish(progress(contents.single())) }
        assertThat(achievements()["Quiz Master"]!!.completedCount).isEqualTo(1)
    }

    @Test
    fun `only some contributions of a day count, and the next day counts again`() {
        set(CONTRIBUTIONS_PER_DAY, 2)
        fun activity(kind: ForumActivity) = List(4) { ForumActivityEvent(student.id, courseId, courseId, kind) }
        fun questions() = List(4) { AskedTutorAQuestionEvent(student.id, courseId, TutorCategory.LECTURE) }
        fun day() = publish(*(ForumActivity.entries.filter { it != ForumActivity.THREAD }.flatMap { activity(it) } + questions()).toTypedArray())
        day()
        assertThat(xp()).isEqualTo(2 * 20 + 2 * 80)
        assertThat(achievements()["Forum Answer"]!!.completedCount).isEqualTo(2)
        assertThat(achievements()["Curious"]!!.completedCount).isEqualTo(2)
        jdbc.update("update gamification.daily_amount set day = day - 1")
        day()
        assertThat(achievements()["Curious"]!!.completedCount).isEqualTo(4)
        assertThat(xp()).isEqualTo(2 * (2 * 20 + 2 * 80) + 30)
    }

    @Test
    fun `clicking through all files and cards at once is worth no more than a long day`() {
        set(SELF_REPORTED_PER_DAY, 15)
        val files = List(3) { file() }
        publish(*files.map { MediaRecordInfoEvent(it, MediaType.DOCUMENT, null, 10) }.toTypedArray())
        publish(*files.map { MediaRecordWorkedOnEvent(student.id, it, false) }.toTypedArray())
        assertThat(xp()).isEqualTo(2 * 15)
        contents = listOf(quiz(type = ContentType.FLASHCARDS))
        repeat(4) { publish(progress(contents.single(), responses = 5)) }
        assertThat(xp()).isEqualTo(2 * 15 + 2 * 15)
    }

    @Test
    fun `a file that is in no content gives nothing`() {
        publish(MediaRecordWorkedOnEvent(student.id, UUID.randomUUID(), false))
        assertThat(xp()).isZero()
    }

    @Test
    fun `those who teach a course get nothing for its contents, but for helping in the forum`() {
        for (role in listOf(UserRoleInCourse.TUTOR, UserRoleInCourse.ADMINISTRATOR)) {
            val teacher = userInCourse(courseId, role)
            every { courseApi.membershipsOfUser(teacher.id, any()) } returns listOf(CourseMembership(teacher.id, courseId, role, course(courseId)))
            members += teacher.id
            set(SUBMISSION_ITEM_CHANCE, 1.0)
            val video = file()
            val submission = quiz(type = ContentType.SUBMISSION)
            val quizzes = List(2) { quiz() }
            contents += quizzes + submission + quiz(type = ContentType.FLASHCARDS) + quiz(type = ContentType.ASSIGNMENT)
            assertThat(quests.daily(teacher.id, listOf(courseId)).getValue(courseId).quests.map { it.rewardPoints }).isNotEmpty().containsOnly(0)
            publish(
                *contents.map { progress(it, responses = 5, user = teacher) }.toTypedArray(),
                StageCompletedEvent(courseId, chapterId, UUID.randomUUID(), teacher.id),
                ChapterCompletedEvent(courseId, chapterId, teacher.id),
                CourseCompletedEvent(courseId, teacher.id),
                SubmissionCompletedEvent(teacher.id, submission.id),
                MediaRecordWorkedOnEvent(teacher.id, video, false),
            )
            assertThat(xp(teacher)).describedAs("$role").isZero()
            assertThat(coins(teacher)).isEqualTo(500)
            assertThat(run("""{ achievementsByCourseId(courseId: "$courseId") $fields }""", teacher).path("achievementsByCourseId").listOf<Achievement>())
                .anyMatch { it.name == "Quizzer" && it.completed }
            assertThat(jdbc.queryForObject("select count(*) from gamification.player_item where user_id = ?", Int::class.java, teacher.id)).isEqualTo(2)
            publish(ForumActivityEvent(teacher.id, courseId, courseId, ForumActivity.ANSWER_ACCEPTED))
            assertThat(xp(teacher)).isEqualTo(80)
        }
    }

    @Test
    fun `media count by length, once`() {
        val video = file()
        val document = file()
        publish(MediaRecordInfoEvent(video, MediaType.VIDEO, 600f, null), MediaRecordInfoEvent(document, MediaType.DOCUMENT, null, 7))
        publish(MediaRecordWorkedOnEvent(student.id, video, false), MediaRecordWorkedOnEvent(student.id, document, false))
        publish(MediaRecordWorkedOnEvent(student.id, video, true))
        assertThat(xp()).isEqualTo(20 + 14)
        publish(MediaRecordWorkedOnEvent(student.id, file(), false))
        assertThat(xp()).describedAs("of unknown length").isEqualTo(36)
    }

    @Test
    fun `a submission gives coins and with luck an item`() {
        set(SUBMISSION_ITEM_CHANCE, 1.0)
        contents = listOf(quiz(type = ContentType.SUBMISSION))
        val event = SubmissionCompletedEvent(student.id, contents.single().id)
        publish(event)
        publish(event)
        assertThat(xp()).isEqualTo(30)
        assertThat(coins()).isEqualTo(1000)
        assertThat(jdbc.queryForObject("select count(*) from gamification.player_item", Int::class.java)).isEqualTo(3)
    }

    @Test
    fun `a submission graded again gives experience only for tasks solved for the first time`() {
        contents = listOf(quiz(type = ContentType.SUBMISSION))
        val (first, second) = List(2) { UUID.randomUUID() }
        fun graded(firstScore: Float, secondScore: Float) = publish(
            progress(contents.single()).copy(
                responses = listOf(first to firstScore, second to secondScore).map { (id, score) -> ItemResponse(id, score, emptyList(), emptyList()) },
            ),
        )
        graded(1f, 0.2f)
        assertThat(xp()).isEqualTo(30)
        graded(0.9f, 0.2f)
        assertThat(xp()).isEqualTo(30)
        graded(0.9f, 0.7f)
        assertThat(xp()).isEqualTo(60)
        graded(0f, 0f)
        graded(1f, 1f)
        assertThat(xp()).isEqualTo(60)
    }

    @Test
    fun `an achievement gives coins, experience and a harder follow-up`() {
        contents = List(5) { quiz() }
        publish(*contents.take(4).map { progress(it) }.toTypedArray())
        assertThat(achievements()["Quiz Master"]).isEqualTo(Achievement("Quiz Master", false, 4, 5, false))
        assertThat(achievements()["Quizzer"]!!.completed).isTrue()
        publish(progress(contents[4], correctness = 0.9))
        assertThat(achievements()["Quiz Master"]!!.completed).isFalse()
        publish(progress(contents[4]))
        assertThat(achievements()["Quiz Master"]).isEqualTo(Achievement("Quiz Master", true, 5, 5, false))
        assertThat(achievements()["Quiz Master 2"]).isEqualTo(Achievement("Quiz Master 2", false, 5, 15, true))
        assertThat(coins()).isEqualTo(500 + 2 * 1000)
        assertThat(xp()).isEqualTo(2 * 30)
        assertThat(published.of<AchievementCompletedEvent>()).hasSize(2).allMatch { it.userId == student.id && it.courseId == courseId }

        publish(*List(10) { progress(contents[0]) }.toTypedArray())
        assertThat(achievements()["Quiz Master 2"]!!.completedCount).describedAs("the same quiz at will").isEqualTo(5)
        publish(*List(10) { progress(contents[0], correctness = 0.9, success = false, wasDue = true) }.toTypedArray())
        assertThat(achievements()["Quizzer"]!!.completed).isTrue()
        publish(*List(10) { progress(contents[0], wasDue = true) }.toTypedArray())
        assertThat(achievements()["Quiz Master 2"]!!.completed).isTrue()
        assertThat(achievements()["Quiz Master 3"]!!.requiredCount).isEqualTo(45)
    }

    @Test
    fun `login streaks count days`() {
        val login = """mutation { loginUser(courseId: "$courseId") }"""
        fun nextDay() = jdbc.update("update gamification.login_streak set last_day = last_day - 1")
        repeat(2) { run(login).path("loginUser").entity(UUID::class.java).isEqualTo(student.id) }
        assertThat(achievements()["Login Achievement"]!!.completedCount).isEqualTo(1)
        nextDay()
        run(login).errors().verify()
        assertThat(achievements()["Login Achievement"]!!.completedCount).isEqualTo(2)
        nextDay()
        nextDay()
        run(login).errors().verify()
        assertThat(achievements()["Login Achievement"]!!.completedCount).isEqualTo(1)

        assertThat(achievements()["A First Start"]!!.completed).isFalse()
        publish(ChapterCompletedEvent(courseId, chapterId, student.id))
        assertThat(achievements()["A First Start"]!!.completed).isTrue()
        assertFails(login, "NoAccessToCourseException", testUser())
    }

    @Test
    fun `nothing is awarded while a feature is off`() {
        contents = listOf(quiz())
        switchOff(Feature.XP)
        switchOff(Feature.ACHIEVEMENTS, courseId)
        switchOff(Feature.LEADERBOARDS)
        switchOff(Feature.LOGIN_STREAKS)
        publish(progress(contents.single(), responses = 10))
        assertThat(xp()).isZero()
        assertThat(achievements()).isEmpty()
        assertFails("""mutation { loginUser(courseId: "$courseId") }""", "FeatureDisabledException")
        set(Feature.XP.switch, true)
        set(Feature.ACHIEVEMENTS.switch, true, courseId)
        assertThat(xp()).isZero()
        assertThat(achievements()["Quiz Master"]!!.completedCount).isZero()
        assertThat(achievements()).doesNotContainKeys("Login Achievement", "A First Start")
        assertThat(jdbc.queryForObject("select count(*) from gamification.leaderboard_score", Int::class.java)).isZero()
    }

    /** A submission, handed in and graded, and a video, each new. */
    private fun publishWorkInCourse() {
        val submission = quiz(type = ContentType.SUBMISSION)
        val video = video()
        val record = UUID.randomUUID()
        contents = listOf(submission, video)
        mediaLinks[record] = listOf(video.id)
        publish(
            progress(submission, responses = 1),
            SubmissionCompletedEvent(student.id, submission.id),
            MediaRecordWorkedOnEvent(student.id, record, false),
        )
    }

    @Test
    fun `switches of the course count for submissions and media`() {
        switchOff(Feature.XP, courseId)
        publishWorkInCourse()
        assertThat(xp()).isZero()
        assertThat(coins()).isEqualTo(1000)
        set(GAMIFICATION, false, courseId)
        publishWorkInCourse()
        assertThat(coins()).isEqualTo(1000)
        set(GAMIFICATION, true, courseId)
        set(Feature.XP.switch, true, courseId)
        publishWorkInCourse()
        assertThat(xp()).isEqualTo(30 + 30 + 2)
        assertThat(coins()).isEqualTo(1500)
    }

    @Test
    fun `media in several courses count if one of the user's courses rewards them`() {
        fun videoIn(course: UUID) = video().let { it.copy(metadata = it.metadata.copy(courseId = course)) }
        val otherCourse = UUID.randomUUID()
        val here = videoIn(courseId)
        val there = videoIn(otherCourse)
        contents = listOf(here, there)
        val record = UUID.randomUUID()
        mediaLinks[record] = listOf(here.id, there.id)
        switchOff(Feature.XP, courseId)
        publish(MediaRecordWorkedOnEvent(student.id, record, false))
        assertThat(xp()).isZero()
        val memberships = listOf(courseId, otherCourse).map { CourseMembership(student.id, it, UserRoleInCourse.STUDENT, course(it)) }
        every { courseApi.membershipsOfUser(student.id, any()) } returns memberships
        repeat(2) { publish(MediaRecordWorkedOnEvent(student.id, record, true)) }
        assertThat(xp()).isEqualTo(2)
    }

    @Test
    fun `the master switch and the user's own choice stop everything`() {
        contents = listOf(quiz())
        set(GAMIFICATION, false)
        publish(progress(contents.single(), responses = 10))
        set(GAMIFICATION, true)
        choices[student.id] = Gamification.ALL_GAMIFICATION_DISABLED
        publish(progress(contents.single(), responses = 10))
        assertThat(achievements()).isEmpty()
        assertThat(jdbc.queryForObject("select count(*) from gamification.player", Int::class.java)).isZero()
    }

    @Test
    fun `others see achievements of shared courses only`() {
        val query = """{ achievementsByUserId(userId: "${student.id}") $fields }"""
        run(query).path("achievementsByUserId").entityList(Any::class.java).hasSize(8)
        run("{ achievementsByUserId $fields }").path("achievementsByUserId").entityList(Any::class.java).hasSize(8)
        val mate = userInCourse(courseId)
        run(query, mate).path("achievementsByUserId").entityList(Any::class.java).hasSize(0)
        contents = List(2) { quiz() }
        publish(*contents.map { progress(it) }.toTypedArray())
        val shown = run(query, mate).path("achievementsByUserId").listOf<Map<String, Any?>>().single()
        assertThat(shown).containsEntry("name", "Quizzer").containsEntry("completed", true)
            .containsEntry("completedCount", null).containsEntry("requiredCount", null).containsEntry("trackingStartTime", null)
        members -= student.id
        run(query, mate).path("achievementsByUserId").entityList(Any::class.java).hasSize(0)
        members += student.id
        run(query, userInCourse(UUID.randomUUID())).path("achievementsByUserId").entityList(Any::class.java).hasSize(0)
        assertFails("""{ achievementsByCourseId(courseId: "$courseId") { name } }""", "NoAccessToCourseException", testUser())
    }

    @Test
    fun `deleting a course removes what belongs to it`() {
        contents = listOf(quiz())
        publish(progress(contents.single(), responses = 10))
        publish(ContentChangeEvent(listOf(contents.single().id), CrudOperation.DELETE))
        assertThat(jdbc.queryForObject("select count(*) from gamification.quiz_best", Int::class.java)).isZero()
        publish(CourseChangeEvent(courseId, CrudOperation.DELETE))
        assertThat(jdbc.queryForObject("select count(*) from gamification.achievement_progress", Int::class.java)).isZero()
        assertThat(jdbc.queryForObject("select count(*) from gamification.leaderboard_score", Int::class.java)).isZero()
        assertThat(xp()).isEqualTo(20)
    }
}
