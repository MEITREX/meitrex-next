package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.ai.CompletedContents
import de.unistuttgart.iste.meitrex.contracts.event.ChapterCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ItemResponse
import de.unistuttgart.iste.meitrex.contracts.event.MediaType
import de.unistuttgart.iste.meitrex.contracts.event.StageCompletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.contracts.gamification.UserContentApi
import de.unistuttgart.iste.meitrex.contracts.reward.LearningProgressApi
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.SkillType
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.Executors

class ProgressTest(
    @Autowired val events: DomainEvents,
    @Autowired val settings: SettingsService,
    @Autowired val jdbc: JdbcTemplate,
    @Autowired val learningProgress: LearningProgressApi,
    @Autowired val userContents: UserContentApi,
    @Autowired val completedContents: CompletedContents,
) : ContentModuleTest() {
    /** The settings service caches values that the test support deletes behind its back. */
    @AfterEach
    fun resetSettings() = settings.all.filter { it.key.startsWith("content.") }.forEach { settings.reset(it.key, null) }

    private val fields = "{ isLearned isDueForReview learningInterval lastLearnDate nextLearnDate log { success correctness hintsUsed timeToComplete } }"

    private fun progressOf(contentId: UUID) =
        query("""{ contentsByIds(ids: ["$contentId"]) { isAvailableToBeWorkedOn userProgressData $fields } }""")

    private fun available(contentId: UUID) = contentApi.isAvailableToBeWorkedOn(contentId, student.id)

    private fun learnedDaysAgo(contentId: UUID, days: Int) {
        succeed(contentId)
        jdbc.update("update content.progress set last_learned_at = now() - make_interval(days => ?) where content_id = ?", days, contentId)
    }

    @Test
    fun `nothing is learned at first and reading stores nothing`() {
        val id = quiz(interval = 5)
        progressOf(id).path("contentsByIds[0].userProgressData").matchesJson(
            """{ "isLearned": false, "isDueForReview": false, "learningInterval": 5, "lastLearnDate": null, "nextLearnDate": null, "log": [] }""",
        )
        assertThat(jdbc.queryForObject("select count(*) from content.progress", Int::class.java)).isZero()
    }

    @Test
    fun `an event reaches the log and is passed on with skills`() {
        val id = quiz(interval = 2)
        val item = (contentApi.contentsByIds(listOf(id)).single() as Assessment).items.single()
        events.publish(
            ContentProgressedEvent(
                student.id, id, success = true, correctness = 1.0, hintsUsed = 1, timeToComplete = 77, mediaType = MediaType.VIDEO,
                responses = listOf(ContentProgressedEvent.Response(item.id, 0.5f), ContentProgressedEvent.Response(UUID.randomUUID(), 1f)),
            ),
        )
        await().atMost(Duration.ofSeconds(5)).untilAsserted {
            assertThat(jdbc.queryForObject("select count(*) from content.progress_log", Int::class.java)).isEqualTo(1)
        }

        val updated = published.of<UserProgressUpdatedEvent>().single()
        assertThat(updated.responses).containsExactly(ItemResponse(item.id, 0.5f, item.associatedSkills.map { it.id }, listOf(BloomLevel.APPLY)))
        assertThat(listOf(updated.chapterId, updated.courseId)).containsExactly(chapterId, courseId)
        assertThat(updated.attempt).isEqualTo(1)
        assertThat(updated.mediaType).isEqualTo(MediaType.VIDEO)
        progressOf(id).path("contentsByIds[0].userProgressData").matchesJson(
            """{ "isLearned": true, "isDueForReview": false, "learningInterval": 4,
                 "log": [{ "success": true, "correctness": 1.0, "hintsUsed": 1, "timeToComplete": 77 }] }""",
        )
    }

    @Test
    fun `an attempt says whether the content was due for repetition`() {
        val id = quiz(interval = 1)
        fun wasDue(): Boolean {
            succeed(id)
            return published.of<UserProgressUpdatedEvent>().last().wasDueForReview
        }
        fun learned(daysAgo: Int) =
            jdbc.update("update content.progress set learning_interval = 2, last_learned_at = now() - make_interval(days => ?)", daysAgo)

        assertThat(listOf(wasDue(), wasDue())).containsExactly(false, false)
        learned(daysAgo = 1)
        assertThat(wasDue()).isFalse()
        learned(daysAgo = 3)
        assertThat(listOf(wasDue(), wasDue())).containsExactly(true, false)
        learned(daysAgo = 3)
        settings.set("content.repetition.enabled", false, null)
        assertThat(wasDue()).isFalse()
    }

    @Test
    fun `a repeated delivery counts once, another attempt counts again`() {
        val id = quiz()
        val event = ContentProgressedEvent(student.id, id, success = false, correctness = 0.1)
        repeat(2) { progress.record(event) }
        succeed(id)
        val updates = published.of<UserProgressUpdatedEvent>()
        assertThat(updates.map { it.attempt }).containsExactly(1, 2)
        assertThat(updates[1].sequenceNo).isGreaterThan(updates[0].sequenceNo)
        progressOf(id).path("contentsByIds[0].userProgressData.log[*].success").entityList(Boolean::class.javaObjectType).containsExactly(true, false)
        progress.record(ContentProgressedEvent(student.id, UUID.randomUUID(), true, 1.0)) // deleted in the meantime
        assertThat(published.of<UserProgressUpdatedEvent>()).hasSize(2)
    }

    @Test
    fun `sequence numbers are unique and attempts count the log entries`() {
        val contents = List(3) { quiz("q$it") }
        val users = List(3) { userInCourse(courseId) }
        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            (1..3).flatMap { contents.flatMap { content -> users.map { user -> executor.submit { succeed(content, user) } } } }.forEach { it.get() }
        }
        val updates = published.of<UserProgressUpdatedEvent>()
        assertThat(updates.map { it.sequenceNo }).hasSize(27).doesNotHaveDuplicates()
        for (attempts in updates.groupBy { it.userId to it.contentId }.values) {
            assertThat(attempts.sortedBy { it.sequenceNo }.map { it.attempt }).containsExactly(1, 2, 3)
        }
        val progress = learningProgress.progressInCourse(courseId, users.map { it.id })
        assertThat(progress.values.flatten().map { it.log.size }).hasSize(9).containsOnly(3)
    }

    @Test
    fun `progress in a course is listed by user, newest entry first`() {
        val id = quiz(interval = 1)
        val foreign = quiz(chapter = otherChapterId)
        val other = userInCourse(courseId)
        progress.record(ContentProgressedEvent(student.id, id, success = false, correctness = 0.2))
        succeed(id)
        succeed(foreign)
        progress.record(ContentProgressedEvent(other.id, id, success = false, correctness = 0.3))
        val result = learningProgress.progressInCourse(courseId, listOf(student.id, other.id, UUID.randomUUID()))
        assertThat(result.keys).containsExactlyInAnyOrder(student.id, other.id)
        val mine = result.getValue(student.id).single()
        assertThat(mine.contentId).isEqualTo(id)
        assertThat(mine.log.map { it?.success }).containsExactly(true, false)
        assertThat(mine.nextLearnDate).isEqualTo(mine.lastLearnDate?.plusDays(2))
        assertThat(result.getValue(other.id).single().isLearned).isFalse()
        assertThat(completedContents.completedBy(student.id, listOf(id, foreign, UUID.randomUUID()))).containsExactlyInAnyOrder(id, foreign)
        assertThat(completedContents.completedBy(other.id, listOf(id))).isEmpty()
    }

    @Test
    fun `other modules see a course as the user does`() {
        val (first, second) = List(2) { quiz("q$it") }
        val section = section()
        stage(section, listOf(first))
        stage(section, listOf(second))
        succeed(first)
        for ((user, open) in listOf(student to true, admin to false)) {
            val contents = userContents.contentsOfCourse(courseId, user.id).associateBy { it.id }
            assertThat(contents.getValue(second).isAvailableToBeWorkedOn).isEqualTo(open)
            assertThat(contents.getValue(second).required).isTrue()
            assertThat(contents.getValue(first).userProgressData.log).hasSize(if (open) 1 else 0)
            assertThat((contents.getValue(first) as Assessment).items).hasSize(1)
            val stages = userContents.sectionsOfCourse(courseId, user.id).single().stages
            assertThat(stages.map { it.isAvailableToBeWorkedOn }).containsExactly(true, open)
            assertThat(stages.map { it.requiredContentsProgress }).containsExactly(if (open) 100.0 else 0.0, 0.0)
        }
    }

    @Test
    fun `stage, chapter and course are completed once`() {
        val (required, optional, loose) = List(3) { media("m$it") }
        val inOtherChapter = media(chapter = secondChapterId)
        val stage = stage(section(), listOf(required), listOf(optional))

        succeed(required)
        assertThat(published.of<StageCompletedEvent>()).containsExactly(StageCompletedEvent(courseId, chapterId, stage, student.id))
        succeed(optional)
        assertThat(published.of<ChapterCompletedEvent>()).isEmpty()
        succeed(loose)
        assertThat(published.of<ChapterCompletedEvent>()).containsExactly(ChapterCompletedEvent(courseId, chapterId, student.id))
        progress.record(ContentProgressedEvent(student.id, inOtherChapter, success = false, correctness = 0.0))
        assertThat(published.of<CourseCompletedEvent>()).isEmpty()
        succeed(inOtherChapter)
        assertThat(published.of<CourseCompletedEvent>()).containsExactly(CourseCompletedEvent(courseId, student.id))

        listOf(required, optional, loose, inOtherChapter).forEach { succeed(it) }
        assertThat(published.of<StageCompletedEvent>()).hasSize(1)
        assertThat(published.of<ChapterCompletedEvent>()).hasSize(2)
        assertThat(published.of<CourseCompletedEvent>()).hasSize(1)
    }

    @Test
    fun `contents finished at the same time complete the stage exactly once`() {
        val ids = List(8) { media("m$it") }
        stage(section(), ids)
        Executors.newVirtualThreadPerTaskExecutor().use { executor -> ids.map { executor.submit { succeed(it) } }.forEach { it.get() } }
        assertThat(published.of<StageCompletedEvent>()).hasSize(1)
        assertThat(published.of<CourseCompletedEvent>()).hasSize(1)
    }

    @Test
    fun `stages unlock in order, and what is finished stays available`() {
        val (first, second, third) = List(3) { media("m$it") }
        val section = section()
        val stages = listOf(first, second, third).map { stage(section, listOf(it)) }
        assertThat(listOf(first, second, third).map { available(it) }).containsExactly(true, false, false)
        succeed(first)
        succeed(second)
        assertThat(contentApi.contentIdsAvailableTo(student.id, listOf(courseId))).containsExactlyInAnyOrder(first, second, third)

        val added = media("added later")
        query(
            """mutation { mutateSection(sectionId: "$section") {
                 updateStage(input: { id: "${stages[0]}", requiredContents: ["$first", "$added"], optionalContents: [] }) { isAvailableToBeWorkedOn } } }""",
            admin,
        ).errors().verify()
        assertThat(available(second)).isTrue()
        progressOf(second).path("contentsByIds[0].isAvailableToBeWorkedOn").entity(Boolean::class.javaObjectType).isEqualTo(true)
    }

    @Test
    fun `tells which students may work on a content`() {
        val classmate = userInCourse(courseId)
        val (first, second) = List(2) { media("m$it") }
        val section = section()
        listOf(first, second).forEach { stage(section, listOf(it)) }
        succeed(first)
        val ids = listOf(student.id, classmate.id)
        fun may(contentId: UUID) = contentApi.studentsWhoMayWorkOn(contentId, ids)
        assertThat(may(first)).containsExactlyInAnyOrderElementsOf(ids)
        assertThat(may(second)).containsExactly(student.id)
        for (id in ids) for (content in listOf(first, second)) {
            assertThat(contentApi.isAvailableToBeWorkedOn(content, id)).isEqualTo(id in may(content))
        }
        assertThat(may(UUID.randomUUID())).isEmpty()
        every { courses.chaptersByIds(any()) } answers {
            firstArg<List<UUID>>().map { chapter(it, courseId, startDate = OffsetDateTime.now().plusDays(1)) }
        }
        assertThat(may(second)).isEmpty()
    }

    @Test
    fun `stage order can be switched off`() {
        val locked = media("b")
        val section = section()
        stage(section, listOf(media("a")))
        stage(section, listOf(locked))
        assertThat(available(locked)).isFalse()
        settings.set(STAGES_IN_ORDER.key, false, null)
        assertThat(available(locked)).isTrue()
    }

    @Test
    fun `learned contents become due unless repetition is off`() {
        val id = quiz(interval = 1)
        learnedDaysAgo(id, 3)
        fun due() = progressOf(id).path("contentsByIds[0].userProgressData.isDueForReview").entity(Boolean::class.javaObjectType)
        due().isEqualTo(true)
        settings.set(REPETITION_ENABLED.key, false, null)
        due().isEqualTo(false)
    }

    @Test
    fun `students see their own progress, tutors that of others`() {
        val id = media()
        succeed(id)
        fun ask(user: LoggedInUser) =
            query("""{ contentsByIds(ids: ["$id"]) { progressDataForUser(userId: "${student.id}") { isLearned } } }""", user)
        for (user in listOf(student, userInCourse(courseId, UserRoleInCourse.TUTOR))) {
            ask(user).path("contentsByIds[0].progressDataForUser.isLearned").entity(Boolean::class.javaObjectType).isEqualTo(true)
        }
        ask(userInCourse(courseId)).fails("NoAccessToCourseException")
    }

    // --- suggestions ---

    private fun suggestions(amount: Int = 10, arguments: String = "", chapters: List<UUID> = listOf(chapterId)) =
        query("""{ suggestionsByChapterIds(chapterIds: ${chapters.gql()}, amount: $amount $arguments) { type content { id } } }""")

    private fun suggested(amount: Int = 10, arguments: String = "") = suggestions(amount, arguments).uuids("suggestionsByChapterIds[*].content.id")

    @Test
    fun `suggestions put required, urgent, new and rewarding contents first`() {
        val optional = media("optional", dueInDays = -9)
        val later = media("later", dueInDays = 5)
        val soon = media("soon", dueInDays = 1)
        val rewarding = media("rewarding", dueInDays = 5, rewardPoints = 50)
        media("outside of sections")
        val section = section()
        stage(section, listOf(later, soon, rewarding), listOf(optional))
        stage(section, listOf(media("locked", dueInDays = -5)))
        assertThat(suggested()).containsExactly(soon, rewarding, later, optional)
        assertThat(suggested(amount = 2)).containsExactly(soon, rewarding)
        assertThat(suggested(amount = -1)).isEmpty()
        succeed(soon)
        assertThat(suggested()).containsExactly(rewarding, later, optional)
        suggestions(chapters = listOf(otherChapterId)).fails("NoAccessToCourseException")
    }

    @Test
    fun `due contents are suggested as repetition, after new ones of the same day`() {
        val due = quiz("due", interval = 1)
        val notDue = quiz("not due", interval = 100)
        val new = quiz("new", dueInDays = -1, skillTypes = listOf(SkillType.APPLY))
        stage(section(), listOf(due, notDue, new, media("media", dueInDays = 3)))
        succeed(notDue)
        learnedDaysAgo(due, 2) // its interval is 2 now, so it is due today, as is "new"
        assertThat(suggested().take(2)).containsExactly(new, due)
        suggestions().path("suggestionsByChapterIds[*].type").entityList(String::class.java).containsExactly("NEW_CONTENT", "REPETITION", "NEW_CONTENT")
        assertThat(suggested(arguments = ", skillTypes: [REMEMBER]")).containsExactly(due)
    }

    @Test
    fun `the data of a user is deleted, in one course or everywhere`() {
        val here = media()
        val there = media(chapter = otherChapterId)
        stage(section(), listOf(here))
        val other = userInCourse(courseId)
        listOf(student, other).forEach { user -> listOf(here, there).forEach { succeed(it, user) } }
        fun rows(user: LoggedInUser) = listOf("progress", "progress_log", "completed_stage")
            .map { jdbc.queryForObject("select count(*) from content.$it where user_id = ?", Int::class.java, user.id) }
        fun delete(course: UUID?) {
            events.publish(UserDataDeletionEvent(student.id, course))
            await().atMost(Duration.ofSeconds(10)).untilAsserted {
                assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
            }
        }

        delete(courseId) // is a member again
        assertThat(rows(student)).containsExactly(2, 2, 1)
        every { courses.membershipsOfUser(student.id, any()) } returns emptyList()
        delete(courseId)
        assertThat(rows(student)).containsExactly(1, 1, 0)
        repeat(2) { delete(null) }
        assertThat(rows(student)).containsExactly(0, 0, 0)
        assertThat(rows(other)).containsExactly(2, 2, 1)
    }
}
