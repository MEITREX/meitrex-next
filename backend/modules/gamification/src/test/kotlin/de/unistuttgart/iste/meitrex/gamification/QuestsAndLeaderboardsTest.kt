package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivity
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivityEvent
import de.unistuttgart.iste.meitrex.contracts.event.StageCompletedEvent
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.Period
import de.unistuttgart.iste.meitrex.generated.dto.PublicUserInfo
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevel
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevels
import de.unistuttgart.iste.meitrex.generated.dto.Stage
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

@ModuleTest
class QuestsAndLeaderboardsTest(
    @Autowired val quests: QuestService,
    @Autowired val generator: QuestGenerator,
    @Autowired val controller: GamificationController,
    @Autowired val transactions: TransactionTemplate,
) : GamificationTest() {
    private fun daily() = quests.daily(student.id, listOf(courseId)).getValue(courseId)

    private fun nextDay() = jdbc.update("update gamification.quest_set set for_day = for_day - 1")

    @Test
    fun `quests stay the same for a day and pay when they are completed`() {
        contents = listOf(quiz("Joins"), video("Keys"), video("Indexes"))
        val set = daily()
        assertThat(set.quests).hasSize(3).allMatch { !it.completed && it.rewardPoints == 200 }
        assertThat(set.rewardMultiplier).isEqualTo(1.0)
        assertThat(daily().quests.map { it.id }).isEqualTo(set.quests.map { it.id })
        verify(exactly = 1) { userContentApi.contentsOfCourse(courseId, student.id) }

        val aboutContents = set.quests.filter { quest -> contents.any { it.metadata.name in quest.description } }
        assertThat(aboutContents).isNotEmpty()
        set(ACHIEVEMENT_COINS, 0)
        publish(*contents.map { progress(it) }.toTypedArray())
        publish(progress(contents[0]))
        assertThat(daily().quests.filter { it.completed }.map { it.id }).containsAll(aboutContents.map { it.id })
        assertThat(coins()).isEqualTo(500 + 200 * daily().quests.count { it.completed })
    }

    @Test
    fun `completing all quests on consecutive days raises the reward`() {
        contents = listOf(video())
        daily()
        jdbc.update("update gamification.quest set completed_at = now()")
        nextDay()
        assertThat(daily().rewardMultiplier).isEqualTo(1.5)
        assertThat(daily().quests).allMatch { it.rewardPoints == 300 }
        nextDay()
        assertThat(daily().rewardMultiplier).isEqualTo(1.0)
        jdbc.update("update gamification.quest set completed_at = now()")
        nextDay()
        nextDay()
        assertThat(daily().rewardMultiplier).isEqualTo(1.0)
    }

    @Test
    fun `failed and required exercises come first and passed ones never`() {
        switchOff(Feature.ITEMS)
        val failed = quiz("failed", log = listOf(attempt(true, at = OffsetDateTime.now().minusDays(2)), attempt(false)))
        contents = listOf(
            quiz("passed", log = listOf(attempt(true))),
            quiz("locked", available = false),
            quiz("optional", required = false),
            quiz("due", log = listOf(attempt(true)), nextLearnDate = OffsetDateTime.now().minusDays(1)),
            failed,
        )
        val chosen = List(60) { generator().filter { it.name == "Daily Exercise" }.map { quest -> contents.first { it.id == quest.goal.targetId }.metadata.name } }
        assertThat(chosen.map { it.first() }.groupingBy { it }.eachCount().maxBy { it.value }.key).isEqualTo("failed")
        assertThat(chosen.flatten()).doesNotContain("passed", "locked")
    }

    private fun generator() = transactions.execute { generator.generate(student.id, courseId, 3, adaptive = true) }!!

    @Test
    fun `skill quests train a weak skill`() {
        val good = Skill(UUID.randomUUID(), "Joins", "SQL", false)
        val weak = Skill(UUID.randomUUID(), "Views", "SQL", false)
        fun training(name: String, skill: Skill) = quiz(name, log = listOf(attempt(true, 0.5)), items = listOf(Item(UUID.randomUUID(), listOf(skill), listOf(BloomLevel.APPLY))))
        contents = listOf(training("a", good), training("b", weak))
        every { skillLevelApi.skillLevels(student.id, any()) } returns mapOf(good.id to SkillLevels(apply = SkillLevel(1.0, emptyList())))
        val names = List(20) { generator() }.flatten().map { it.name }
        assertThat(names).contains("Honing your skills in b").doesNotContain("Honing your skills in a")
    }

    @Test
    fun `special quests only ask for what is switched on`() {
        switchOff(Feature.ITEMS)
        switchOff(Feature.LEADERBOARDS)
        every { aiApi.enabled } returns false
        val stage = Stage(UUID.randomUUID(), 0, emptyList(), 50.0, emptyList(), 0.0, true)
        every { userContentApi.sectionsOfCourse(courseId, student.id) } returns listOf(Section(UUID.randomUUID(), courseId, "Basics", chapterId, listOf(stage)))
        val set = daily()
        assertThat(set.quests.map { it.description })
            .containsExactlyInAnyOrder("Answer 1 question in the forum.", "Complete the 1. stage in section \"Basics\".")
        publish(
            StageCompletedEvent(courseId, chapterId, stage.id, student.id),
            ForumActivityEvent(student.id, courseId, courseId, ForumActivity.ANSWER),
        )
        assertThat(daily().quests).allMatch { it.completed }
    }

    @Test
    fun `quests for many courses read the user's choice once`() {
        every { userContentApi.contentsOfCourse(any(), any()) } returns emptyList()
        every { userContentApi.sectionsOfCourse(any(), any()) } returns emptyList()
        assertThat(quests.daily(student.id, List(3) { UUID.randomUUID() })).hasSize(3).allSatisfy { _, set -> assertThat(set.quests).isNotEmpty() }
        verify(exactly = 1) { userApi.settings(any()) }
    }

    @Test
    fun `quests last from midnight to midnight in any time zone`() = inEveryZone {
        jdbc.update("delete from gamification.quest_set")
        contents = listOf(video())
        val quest = daily().quests.first()
        assertThat(quest.trackingStartTime).isBeforeOrEqualTo(OffsetDateTime.now())
        assertThat(quest.trackingEndTime).isAfter(OffsetDateTime.now())
        assertThat(quest.trackingStartTime!!.toLocalDate()).isEqualTo(LocalDate.now())
    }

    @Test
    fun `the all-time leaderboard starts on the first day of the course in any time zone`() = inEveryZone {
        val firstDay = LocalDate.of(2026, 10, 1)
        val fromDatabase = firstDay.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC)
        every { courseApi.courseById(courseId) } returns course(courseId).copy(startDate = fromDatabase)
        leaderboard("AllTime").path("getAllTimeCourseLeaderboards[0].startDate").entity(LocalDate::class.java).isEqualTo(firstDay)
    }

    @Test
    fun `without quests a course has an empty set`() {
        fun field(user: LoggedInUser) = controller.dailyQuests(listOf(course(courseId)), user).values.single()
        assertThat(field(testUser()).quests).isEmpty()
        contents = listOf(video())
        switchOff(Feature.QUESTS, courseId)
        assertThat(field(student).quests).isEmpty()
        assertThat(jdbc.queryForObject("select count(*) from gamification.quest_set", Int::class.java)).isZero()
        set(Feature.QUESTS.switch, true, courseId)
        assertThat(field(student).quests).isNotEmpty()
    }

    data class Score(val score: Double, val user: ScoreUser)

    data class ScoreUser(val refUserID: UUID, val xpValue: Int, val name: String)

    private fun leaderboard(period: String, date: LocalDate = LocalDate.now().minusDays(40)) =
        run("""{ get${period}CourseLeaderboards(courseID: "$courseId", date: "$date") { id title startDate period userScores { id score user { id refUserID xpValue name } } } }""")

    private fun scores(period: String): List<Score> =
        leaderboard(period).path("get${period}CourseLeaderboards[0].userScores").listOf<Score>()

    @Test
    fun `leaderboards add up and are sorted`() {
        val other = userInCourse(courseId)
        members += other.id
        contents = listOf(quiz())
        leaderboard("Weekly").path("getWeeklyCourseLeaderboards").entityList(Any::class.java).hasSize(1)
        assertThat(scores("AllTime")).isEmpty()
        publish(progress(contents.single()), progress(contents.single(), user = other))
        publish(progress(contents.single(), user = other, attempt = 2))
        for (period in listOf("Weekly", "Monthly", "AllTime")) {
            assertThat(scores(period).map { it.user.refUserID to it.score }).containsExactly(other.id to 100.0 + 59.0, student.id to 100.0)
        }
        jdbc.update("update gamification.leaderboard_score set start_date = start_date - 7 where period = 'WEEKLY'")
        leaderboard("Weekly").path("getWeeklyCourseLeaderboards").entityList(Any::class.java).hasSize(2)
        leaderboard("Weekly", Period.WEEKLY.startDate(LocalDate.now())).path("getWeeklyCourseLeaderboards").entityList(Any::class.java).hasSize(1)
    }

    @Test
    fun `leaderboards hide who has left or opted out, and are for members`() {
        val gone = userInCourse(courseId)
        val shy = userInCourse(courseId)
        members += listOf(gone.id, shy.id)
        contents = listOf(quiz())
        publish(progress(contents.single()), progress(contents.single(), user = gone), progress(contents.single(), user = shy))
        members -= gone.id
        choices[shy.id] = Gamification.ALL_GAMIFICATION_DISABLED
        assertThat(scores("Weekly").map { it.user.refUserID }).containsExactly(student.id)
        assertFails("""{ getWeeklyCourseLeaderboards(courseID: "$courseId", date: "2026-01-01") { id } }""", "NoAccessToCourseException", testUser())
        assertFails("""{ getWeeklyCourseLeaderboards(courseID: "$courseId", date: "today") { id } }""", "InvalidInputException")
        set(LEADERBOARD_PERIODS, listOf("MONTHLY"))
        leaderboard("Weekly").path("getWeeklyCourseLeaderboards").entityList(Any::class.java).hasSize(0)
        assertThat(scores("Monthly")).hasSize(1)
    }

    @Test
    fun `leaderboards show the user name of those without a nickname`() {
        val plain = userInCourse(courseId)
        members += plain.id
        contents = listOf(quiz())
        every { userApi.publicUserInfos(any()) } answers {
            firstArg<List<UUID>>().map { PublicUserInfo(it, "user-$it", if (it == plain.id) "" else "Nick") }
        }
        publish(progress(contents.single()), progress(contents.single(), user = plain))
        assertThat(scores("Weekly").map { it.user.name }).containsExactlyInAnyOrder("Nick", "user-${plain.id}")
    }

    @Test
    fun `overtaking somebody completes the quest for it`() {
        val other = userInCourse(courseId)
        contents = listOf(quiz())
        publish(progress(contents.single(), correctness = 0.5), progress(contents.single(), user = other))
        daily()
        jdbc.update("delete from gamification.quest")
        jdbc.update(
            """insert into gamification.quest (id, quest_set_id, position, name, description, goal_type, required_count, reward_points, completed_count)
               select gen_random_uuid(), id, 0, '', '', 'RANK_UP', 1, 200, 0 from gamification.quest_set""",
        )
        publish(progress(contents.single(), correctness = 0.1))
        assertThat(daily().quests.single().completed).isFalse()
        publish(progress(contents.single()))
        assertThat(daily().quests.single().completed).isTrue()
    }
}
