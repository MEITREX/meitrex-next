package de.unistuttgart.iste.meitrex.skilllevel

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DomainEvent
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ItemResponse
import de.unistuttgart.iste.meitrex.contracts.event.SkillEntityChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserSkillLevelChangedEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel.ANALYZE
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel.REMEMBER
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel.UNDERSTAND
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.testUser
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.exp

@ModuleTest
class SkillLevelModuleTest(
    @Autowired val service: SkillLevelService,
    @Autowired val controller: SkillLevelController,
    @Autowired val events: DomainEvents,
    @Autowired val published: PublishedEvents,
    @Autowired val jdbc: JdbcTemplate,
) {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    @MockkBean
    lateinit var contents: ContentApi

    private val sequence = AtomicLong()
    private val user = UUID.randomUUID()
    private val course = UUID.randomUUID()
    private val skill = UUID.randomUUID()
    private val used = ConcurrentHashMap.newKeySet<UUID>()

    /** Items and skills the content module has deleted. */
    private val gone = ConcurrentHashMap.newKeySet<UUID>()

    @BeforeEach
    fun contentKnowsWhatIsUsed() {
        every { contents.itemsByIds(any()) } answers { (firstArg<List<UUID>>() - gone).map { Item(it, emptyList(), emptyList()) } }
        every { contents.skillsByCourseId(any()) } answers { (used - gone).map { Skill(it, "s", "c", false) } }
    }

    private fun answer(response: Float, vararg levels: BloomLevel, item: UUID = UUID.randomUUID(), skills: List<UUID> = listOf(skill)) =
        ItemResponse(item, response, skills, levels.toList()).also { used += skills }

    private fun progress(vararg responses: ItemResponse, user: UUID = this.user, course: UUID = this.course) = UserProgressUpdatedEvent(
        sequence.incrementAndGet(), user, UUID.randomUUID(), UUID.randomUUID(), course, 1, true, 1.0, 0, null, responses.toList(), null,
    )

    private fun publishAndWait(vararg all: DomainEvent) {
        all.forEach { events.publish(it) }
        await().atMost(Duration.ofSeconds(10)).untilAsserted { assertThat(count("platform.event_publication")).isZero() }
    }

    private fun count(table: String) = jdbc.queryForObject("select count(*) from $table", Int::class.java)!!

    private fun sigmoid(x: Double) = (1 / (1 + exp(-x))).toFloat()

    @Test
    fun `levels and their log follow the answers`() {
        val (first, second) = answer(1f, REMEMBER, ANALYZE) to answer(0f, REMEMBER, ANALYZE)
        publishAndWait(progress(first, second))

        // as in SkillLevelCalculateLevelsTest of the old service
        val share = 0.5f / (3 * abs(1f - (1 / 3f) * 0.5f))
        val before = 0.5f * share
        val prediction = sigmoid(before.toDouble())
        val secondShare = prediction / (3 * abs(0f - (1 / 3f) * prediction))
        val after = (before + (1 / (1 + 0.05)) * secondShare * (0f - prediction)).toFloat()
        val levels = service.skillLevels(user, listOf(skill)).getValue(skill)
        assertThat(levels.remember!!.value).isCloseTo(sigmoid(after.toDouble()).toDouble(), within(1e-6))
        assertThat(levels.analyze!!.value).isEqualTo(levels.remember!!.value)
        assertThat(levels.create!!.value).isZero()

        val (newest, oldest) = levels.remember!!.log
        assertThat(oldest.associatedItemId).isEqualTo(first.itemId)
        assertThat(oldest.oldValue).isZero()
        assertThat(oldest.newValue).isCloseTo(sigmoid(before.toDouble()).toDouble(), within(1e-6))
        assertThat(oldest.predictedCorrectness).isEqualTo(0.5)
        assertThat(newest.associatedItemId).isEqualTo(second.itemId)
        assertThat(newest.userResponse).isZero()
        assertThat(newest.predictedCorrectness).isCloseTo(prediction.toDouble(), within(1e-6))
        assertThat(newest.oldValue).isEqualTo(oldest.newValue)

        val changes = published.of<UserSkillLevelChangedEvent>()
        assertThat(changes).hasSize(4).allSatisfy { assertThat(it.userId to it.skillId).isEqualTo(user to skill) }
        assertThat(changes.map { it.bloomLevel }).containsExactly(REMEMBER, ANALYZE, REMEMBER, ANALYZE)
    }

    @Test
    fun `a repeated event counts once`() {
        val event = progress(answer(1f, REMEMBER))
        publishAndWait(event, event)
        publishAndWait(event)
        assertThat(service.skillLevels(user, listOf(skill)).getValue(skill).remember!!.log).hasSize(1)
        assertThat(published.of<UserSkillLevelChangedEvent>()).hasSize(1)
    }

    @Test
    fun `three quarters right count as correct`() {
        val (enough, tooLittle) = UUID.randomUUID() to UUID.randomUUID()
        publishAndWait(progress(answer(0.75f, REMEMBER), user = enough), progress(answer(0.74f, REMEMBER), user = tooLittle))
        assertThat(service.skillValues(enough, listOf(skill)).getValue(skill).skillValue).isGreaterThan(0.5)
        assertThat(service.skillValues(tooLittle, listOf(skill)).getValue(skill).skillValue).isLessThan(0.5)
    }

    @Test
    fun `no answer gets lost when a whole class works on the same items`() {
        val items = List(3) { UUID.randomUUID() }
        val students = List(20) { UUID.randomUUID() }
        publishAndWait(*students.map { student -> progress(*items.shuffled().map { answer(1f, UNDERSTAND, item = it) }.toTypedArray(), user = student) }.toTypedArray())
        assertThat(jdbc.queryForList("select attempts from skilllevel.item_difficulty", Int::class.java)).containsExactly(20, 20, 20)
        assertThat(service.statistics(listOf(skill)).getValue(skill).participantCount).isEqualTo(20)
    }

    @Test
    fun `values average the levels above zero, for one user and rounded over at least ten`() {
        val others = List(4) { UUID.randomUUID() }
        fun store(user: UUID, skill: UUID, vararg values: Double) = values.forEachIndexed { i, value ->
            jdbc.update("insert into skilllevel.skill_level values (?, ?, ?, ?)", user, skill, BloomLevel.entries[i].name, value)
        }
        store(user, others[0], 1.0, 1.0, 1.0, 1.0, 1.0, 1.0)
        store(user, others[1], 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        store(user, others[2], 0.3, 0.4, 0.5, 0.6, 0.7, 0.8)
        store(user, others[3], 0.0, 0.0, 0.0, 0.5, 0.0, 0.0)
        store(UUID.randomUUID(), others[2], 0.5, 0.6, 0.7, 0.8, 0.9, 1.0)
        store(UUID.randomUUID(), others[2], 0.2, 0.3, 0.4, 0.5, 0.6, 0.7)

        val skills = (others + skill).map { Skill(it, "s", "c", false) }
        val values = controller.skillValue(skills, testUser(user))
        listOf(1.0, 0.0, 0.55, 0.5, 0.0).forEachIndexed { i, expected ->
            assertThat(values.getValue(skills[i]).skillValue).isCloseTo(expected, within(1e-6))
        }
        fun statistics() = controller.skillAllUsersStats(skills).values.map { it.skillValueSum to it.participantCount }
        repeat(6) { store(UUID.randomUUID(), others[2], 0.25) }
        assertThat(statistics()).describedAs("with nine users").containsOnly(0.0 to 0)

        // 0.55, 0.75, 0.45 and six times 0.25 make 3.25
        store(UUID.randomUUID(), others[2], 0.3)
        val withTen = statistics()[2]
        assertThat(withTen.first).isCloseTo(0.4 * 10, within(1e-6))
        assertThat(withTen.second).isEqualTo(10)
        store(UUID.randomUUID(), others[2], 0.6)
        assertThat(statistics()[2]).describedAs("one more user does not show their value").isEqualTo(withTen)
        assertThat(controller.skillLevels(skills, testUser(user)).getValue(skills[4]).apply!!.value).isZero()
    }

    private fun skillDeleted(id: UUID, operation: CrudOperation = CrudOperation.DELETE) = SkillEntityChangedEvent(id, "s", "c", operation)

    @Test
    fun `deleting a skill deletes what is known about it`() {
        val other = UUID.randomUUID()
        publishAndWait(progress(answer(1f, REMEMBER, skills = listOf(skill, other))))
        publishAndWait(skillDeleted(skill, CrudOperation.UPDATE))
        assertThat(count("skilllevel.skill_level")).isEqualTo(2)

        gone += skill
        publishAndWait(skillDeleted(skill), skillDeleted(skill))
        for (table in listOf("skill_level", "skill_ability", "skill_level_log")) {
            assertThat(jdbc.queryForList("select skill_id from skilllevel.$table", UUID::class.java)).describedAs(table).containsExactly(other)
        }
    }

    @Test
    fun `deleting an item keeps the level reached with it`() {
        val (item, kept) = UUID.randomUUID() to UUID.randomUUID()
        publishAndWait(progress(answer(1f, REMEMBER, item = item), answer(1f, REMEMBER, item = kept)))
        val before = service.skillLevels(user, listOf(skill)).getValue(skill).remember!!
        publishAndWait(ItemChangeEvent(item, CrudOperation.UPDATE))
        assertThat(count("skilllevel.item_difficulty")).isEqualTo(2)

        gone += item
        publishAndWait(ItemChangeEvent(item, CrudOperation.DELETE), ItemChangeEvent(item, CrudOperation.DELETE))
        assertThat(jdbc.queryForList("select id from skilllevel.item_difficulty", UUID::class.java)).containsExactly(kept)
        assertThat(jdbc.queryForList("select item_id from skilllevel.skill_level_log order by id", UUID::class.java)).containsExactly(null, kept)
        assertThat(count("skilllevel.deleted_item")).isZero()
        val after = service.skillLevels(user, listOf(skill)).getValue(skill).remember!!
        assertThat(after.value).isEqualTo(before.value)
        assertThat(after.log.map { it.associatedItemId }).containsExactly(kept)
    }

    @Test
    fun `deleting a content deletes its items`() {
        val kept = UUID.randomUUID()
        val answered = progress(answer(1f, REMEMBER), answer(1f, REMEMBER))
        publishAndWait(answered, progress(answer(1f, REMEMBER, item = kept)))
        publishAndWait(ContentChangeEvent(listOf(answered.contentId), CrudOperation.UPDATE))
        assertThat(count("skilllevel.item_difficulty")).isEqualTo(3)
        repeat(2) { publishAndWait(ContentChangeEvent(listOf(answered.contentId, UUID.randomUUID()), CrudOperation.DELETE)) }
        assertThat(jdbc.queryForList("select id from skilllevel.item_difficulty", UUID::class.java)).containsExactly(kept)
        assertThat(jdbc.queryForList("select item_id from skilllevel.skill_level_log where item_id is not null", UUID::class.java)).containsExactly(kept)
    }

    @Test
    fun `a late answer brings nothing back`() {
        val (item, deletedSkill, kept) = List(3) { UUID.randomUUID() }
        val late = progress(answer(1f, REMEMBER, item = item), answer(1f, REMEMBER, item = kept, skills = listOf(skill, deletedSkill)))
        // the content module has not heard of the deletion of the item yet
        gone += deletedSkill
        publishAndWait(ItemChangeEvent(item, CrudOperation.DELETE), skillDeleted(deletedSkill))
        publishAndWait(late)
        assertThat(jdbc.queryForList("select id from skilllevel.item_difficulty", UUID::class.java)).containsExactly(kept)
        assertThat(jdbc.queryForList("select item_id from skilllevel.skill_level_log", UUID::class.java)).containsExactly(kept)
        assertThat(jdbc.queryForList("select skill_id from skilllevel.skill_ability", UUID::class.java)).containsExactly(skill)

        gone += item
        publishAndWait(progress(answer(1f, REMEMBER, item = item)))
        assertThat(count("skilllevel.item_difficulty")).isEqualTo(1)
        publishAndWait(ItemChangeEvent(UUID.randomUUID().also { gone += it }, CrudOperation.DELETE))
        assertThat(count("skilllevel.deleted_item")).isZero()
    }

    @Test
    fun `a deletion waits for the answer that is being rated`() {
        val answer = progress(answer(1f, REMEMBER))
        val item = answer.responses.single().itemId
        val hasChecked = CountDownLatch(1)
        every { contents.skillsByCourseId(any()) } answers {
            hasChecked.countDown()
            Thread.sleep(500) // without the lock, the deletions would be over before anything is written
            listOf(Skill(skill, "s", "c", false))
        }
        events.publish(answer)
        assertThat(hasChecked.await(10, TimeUnit.SECONDS)).isTrue()
        gone += listOf(item, skill)
        publishAndWait(ItemChangeEvent(item, CrudOperation.DELETE), skillDeleted(skill))
        for (table in listOf("item_difficulty", "skill_level", "skill_ability", "skill_level_log")) {
            assertThat(count("skilllevel.$table")).describedAs(table).isZero()
        }
    }

    @Test
    fun `deletes what is known about a user, in one course or everywhere`() {
        val (other, elsewhere, otherSkill) = List(3) { UUID.randomUUID() }
        every { contents.skillsByCourseId(course) } returns listOf(Skill(skill, "s", "c", false))
        every { contents.skillsByCourseId(elsewhere) } returns listOf(Skill(otherSkill, "s", "c", false))
        for (person in listOf(user, other)) {
            publishAndWait(progress(answer(1f, REMEMBER), user = person), progress(answer(1f, REMEMBER, skills = listOf(otherSkill)), user = person, course = elsewhere))
        }
        fun rows(person: UUID) = listOf("skill_level", "skill_level_log", "skill_ability", "bloom_ability").map { count("skilllevel.$it where user_id = '$person'") }
        assertThat(rows(user)).containsExactly(2, 2, 2, 1)

        every { courses.membershipsInCourse(course) } returns listOf(CourseMembership(user, course, UserRoleInCourse.STUDENT, mockk()))
        publishAndWait(UserDataDeletionEvent(user, course))
        assertThat(rows(user)).describedAs("is a member again").containsExactly(2, 2, 2, 1)

        every { courses.membershipsInCourse(course) } returns emptyList()
        repeat(2) { publishAndWait(UserDataDeletionEvent(user, course)) }
        assertThat(rows(user)).containsExactly(1, 1, 1, 1)
        assertThat(jdbc.queryForList("select skill_id from skilllevel.skill_level where user_id = ?", UUID::class.java, user)).containsExactly(otherSkill)

        repeat(2) { publishAndWait(UserDataDeletionEvent(user, null)) }
        assertThat(rows(user)).containsOnly(0)
        assertThat(rows(other)).containsExactly(2, 2, 2, 1)
    }
}
