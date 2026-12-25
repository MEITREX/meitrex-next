package de.unistuttgart.iste.meitrex.skilllevel

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ItemResponse
import de.unistuttgart.iste.meitrex.contracts.event.SkillEntityChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserProgressUpdatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserSkillLevelChangedEvent
import de.unistuttgart.iste.meitrex.contracts.skilllevel.SkillLevelApi
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.SkillAllUsersStats
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevel
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevelLogItem
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevels
import de.unistuttgart.iste.meitrex.generated.dto.SkillValue
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.DecimalSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.EntityManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.math.roundToInt

val CORRECT_FROM = DecimalSetting(
    "skilllevel.correct-from", "Correct from",
    "How much of an item has to be right (0 to 1) to count as a right answer when the skill level is estimated.",
    default = 0.75, range = 0.0..1.0, overridableInCourse = true,
)

@Configuration
class SkillLevelConfiguration {
    @Bean
    fun skillLevelSettings() = SettingsContribution(CORRECT_FROM)
}

@Component
class SkillLevelListener(private val service: SkillLevelService) {
    @ApplicationModuleListener
    fun on(event: UserProgressUpdatedEvent) = service.rate(event)

    @ApplicationModuleListener
    fun on(event: ItemChangeEvent) {
        if (event.operation == CrudOperation.DELETE) service.deleteItem(event.itemId)
    }

    @ApplicationModuleListener
    fun on(event: SkillEntityChangedEvent) {
        if (event.operation == CrudOperation.DELETE) service.deleteSkill(event.skillId)
    }

    /** Also comes for each content of a deleted chapter or course. */
    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) service.deleteItemsOf(event.contentIds)
    }

    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) = service.deleteUser(event.userId, event.courseId)
}

private const val MIN_PARTICIPANTS = 10
private const val PARTICIPANTS_STEP = 5

/** Shared by those who rate answers, exclusive for those who delete. */
private const val DELETION_LOCK = "hashtextextended('skilllevel.deletion', 0)"

@Service
@Transactional
class SkillLevelService(
    private val items: ItemDifficultyRepository,
    private val skillAbilities: SkillAbilityRepository,
    private val bloomAbilities: BloomAbilityRepository,
    private val levels: SkillLevelRepository,
    private val logs: SkillLevelLogRepository,
    private val entities: EntityManager,
    private val jdbc: JdbcTemplate,
    private val client: JdbcClient,
    private val events: DomainEvents,
    private val settings: SettingsService,
    private val contents: ContentApi,
    private val courses: CourseApi,
) : SkillLevelApi {
    /** Updates the levels of the user from the answers to single items. Does nothing if the event has been handled before. */
    fun rate(event: UserProgressUpdatedEvent) {
        if (event.responses.isEmpty()) return
        // also makes a simultaneous second delivery wait for the first
        val isNew = client.sql("insert into skilllevel.processed_progress (sequence_no) values (?) on conflict do nothing")
            .param(event.sequenceNo).update() == 1
        if (!isNew) return
        val responses = remainingResponses(event)
        if (responses.isEmpty()) return

        val userId = event.userId
        client.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))").param("skilllevel/$userId").query { }
        val skillIds = responses.flatMap { it.skillIds }.distinct()
        val difficulties = lockItems(event.contentId, responses.map { it.itemId }.distinct())
        val skills = skillAbilities.findAllById(skillIds.map { SkillAbilityId(userId, it) }).associateByTo(mutableMapOf()) { it.id.skillId }
        val blooms = bloomAbilities.findByUser(userId).associateByTo(mutableMapOf()) { it.id.bloomLevel }
        val current = levels.find(userId, skillIds).associateByTo(mutableMapOf()) { it.id }
        val correctFrom = settings.get(CORRECT_FROM, event.courseId).toFloat()

        for (response in responses) {
            val skillsOfItem = response.skillIds.map { id -> skills.getOrPut(id) { new(SkillAbilityEntity(SkillAbilityId(userId, id))) } }
            val bloomsOfItem = response.levelsOfBloomsTaxonomy.map { level ->
                blooms.getOrPut(level) { new(BloomAbilityEntity(BloomAbilityId(userId, level))) }
            }
            val prediction = MElo.rate(difficulties.getValue(response.itemId), skillsOfItem + bloomsOfItem, response.response >= correctFrom)
            for (skill in skillsOfItem) for (bloom in bloomsOfItem) {
                val id = SkillLevelId(userId, skill.id.skillId, bloom.id.bloomLevel)
                current.getOrPut(id) { new(SkillLevelEntity(id)) }.change(MElo.level(skill, bloom), response, prediction)
            }
        }
    }

    private fun SkillLevelEntity.change(newValue: Float, response: ItemResponse, prediction: Float) {
        val oldValue = value
        value = newValue
        entities.persist(
            SkillLevelLogEntity(
                id.userId, id.skillId, id.bloomLevel, OffsetDateTime.now(), oldValue, newValue, response.itemId, response.response, prediction,
            ),
        )
        events.publish(UserSkillLevelChangedEvent(id.userId, id.skillId, id.bloomLevel, newValue, oldValue))
    }

    private fun lockItems(contentId: UUID, ids: List<UUID>): Map<UUID, ItemDifficultyEntity> {
        jdbc.batchUpdate(
            "insert into skilllevel.item_difficulty (id, content_id, rating, attempts) values (?, ?, 0, 0) on conflict do nothing",
            ids.sorted().map { arrayOf(it, contentId) },
        )
        return items.findLocked(ids).associateBy { it.id }
    }

    private fun <T : Any> new(entity: T): T = entity.also { entities.persist(it) }

    /**
     * Without answers to what has been deleted in the meantime: they must not bring anything back. The content module
     * is right about that, except for single items, whose deletion it may learn of later than this module.
     */
    private fun remainingResponses(event: UserProgressUpdatedEvent): List<ItemResponse> {
        client.sql("select pg_advisory_xact_lock_shared($DELETION_LOCK)").query { }
        val itemIds = event.responses.map { it.itemId }.distinct()
        val existingItems = contents.itemsByIds(itemIds).map { it.id }.toSet() - deletedItems().toSet()
        val existingSkills = contents.skillsByCourseId(event.courseId).map { it.id }.toSet()
        return event.responses.filter { it.itemId in existingItems }
            .map { response -> response.copy(skillIds = response.skillIds.filter { it in existingSkills }) }
    }

    /** Waits for the answers that are being rated, so that the deletion includes what they write. */
    private fun lockForDeletion() = client.sql("select pg_advisory_xact_lock($DELETION_LOCK)").query { }

    fun deleteSkill(skillId: UUID) {
        lockForDeletion()
        client.sql("delete from skilllevel.skill_level where skill_id = ?").param(skillId).update() // the log goes with it
        client.sql("delete from skilllevel.skill_ability where skill_id = ?").param(skillId).update()
    }

    /** The levels users have reached with the item stay. */
    fun deleteItem(itemId: UUID) {
        lockForDeletion()
        forgetItems(listOf(itemId))
        val announced = deletedItems() + itemId
        val stillInContent = contents.itemsByIds(announced).map { it.id }
        client.sql("delete from skilllevel.deleted_item").update()
        stillInContent.forEach { client.sql("insert into skilllevel.deleted_item (id) values (?)").param(it).update() }
    }

    fun deleteItemsOf(contentIds: List<UUID>) {
        if (contentIds.isEmpty()) return
        lockForDeletion()
        forgetItems(
            client.sql("select id from skilllevel.item_difficulty where content_id in (:ids)").param("ids", contentIds)
                .query(UUID::class.java).list().filterNotNull(),
        )
    }

    /**
     * Deletes what is known about the user, for one course only the skills of the course. The abilities on Bloom's levels
     * come from all courses, so they stay until the whole user is deleted. The difficulty of the items names nobody.
     */
    fun deleteUser(userId: UUID, courseId: UUID?) {
        lockForDeletion()
        if (courseId == null) {
            for (table in listOf("skill_level", "skill_ability", "bloom_ability")) {
                client.sql("delete from skilllevel.$table where user_id = ?").param(userId).update()
            }
            return
        }
        if (courses.membershipsInCourse(courseId).any { it.userId == userId }) return
        val skillIds = contents.skillsByCourseId(courseId).map { it.id }.ifEmpty { return }
        for (table in listOf("skill_level", "skill_ability")) {
            client.sql("delete from skilllevel.$table where user_id = :user and skill_id in (:skills)").param("user", userId).param("skills", skillIds).update()
        }
    }

    private fun forgetItems(ids: List<UUID>) {
        if (ids.isEmpty()) return
        client.sql("update skilllevel.skill_level_log set item_id = null where item_id in (:ids)").param("ids", ids).update()
        client.sql("delete from skilllevel.item_difficulty where id in (:ids)").param("ids", ids).update()
    }

    private fun deletedItems() = client.sql("select id from skilllevel.deleted_item").query(UUID::class.java).list().filterNotNull()

    /** Has an entry for each of [skillIds]; levels are 0 where the user has not answered anything. */
    @Transactional(readOnly = true)
    override fun skillLevels(userId: UUID, skillIds: List<UUID>): Map<UUID, SkillLevels> {
        val values = levels.find(userId, skillIds).associate { it.id to it.value }
        val log = logs.findByUserIdAndSkillIdInOrderByIdDesc(userId, skillIds).groupBy { SkillLevelId(it.userId, it.skillId, it.bloomLevel) }
        return skillIds.associateWith { skillId ->
            fun level(bloomLevel: BloomLevel): SkillLevel {
                val id = SkillLevelId(userId, skillId, bloomLevel)
                return SkillLevel(values[id]?.asDouble() ?: 0.0, log[id].orEmpty().mapNotNull { it.toDto() })
            }
            SkillLevels(
                remember = level(BloomLevel.REMEMBER),
                understand = level(BloomLevel.UNDERSTAND),
                apply = level(BloomLevel.APPLY),
                analyze = level(BloomLevel.ANALYZE),
                evaluate = level(BloomLevel.EVALUATE),
                create = level(BloomLevel.CREATE),
            )
        }
    }

    /** One number for each skill: the average of the levels above 0. */
    @Transactional(readOnly = true)
    fun skillValues(userId: UUID, skillIds: Collection<UUID>): Map<UUID, SkillValue> {
        val values = levels.find(userId, skillIds).groupBy({ it.id.skillId }, { it.value }).mapValues { (_, all) -> all.averageAboveZero() }
        return skillIds.associateWith { SkillValue(it, values[it]?.asDouble() ?: 0.0) }
    }

    /**
     * The average of the values of all users that have one, as in [skillValues], times their number. Both are 0 for fewer
     * than [MIN_PARTICIPANTS] users. The average is rounded to one decimal and the number down to a multiple of
     * [PARTICIPANTS_STEP]: exact ones would show the value of one user to whoever compares them before and after that user's answer.
     */
    @Transactional(readOnly = true)
    fun statistics(skillIds: Collection<UUID>): Map<UUID, SkillAllUsersStats> {
        val found = if (skillIds.isEmpty()) emptyMap() else client.sql(
            """select skill_id, sum(value) as sum, count(*) as participants from (
                   select skill_id, coalesce(avg(value) filter (where value > 0), 0) as value
                   from skilllevel.skill_level where skill_id in (:skills) group by skill_id, user_id) as per_user
               group by skill_id having count(*) >= :min""",
        ).param("skills", skillIds).param("min", MIN_PARTICIPANTS).query { row, _ ->
            val participants = row.getInt("participants")
            val average = (row.getDouble("sum") / participants * 10).roundToInt() / 10.0
            val shown = participants - participants % PARTICIPANTS_STEP
            SkillAllUsersStats(row.getObject("skill_id", UUID::class.java), average * shown, shown)
        }.list().associateBy { it.skillId }
        return skillIds.associateWith { found[it] ?: SkillAllUsersStats(it, 0.0, 0) }
    }

    private fun List<Float>.averageAboveZero(): Float = filter { it > 0f }.let { if (it.isEmpty()) 0f else it.sum() / it.size }

    /** Null if the item has been deleted, because the schema requires its id. */
    private fun SkillLevelLogEntity.toDto(): SkillLevelLogItem? = itemId?.let {
        SkillLevelLogItem(
            date = date,
            difference = (newValue - oldValue).asDouble(),
            oldValue = oldValue.asDouble(),
            newValue = newValue.asDouble(),
            associatedItemId = it,
            userResponse = userResponse.asDouble(),
            predictedCorrectness = predictedCorrectness.asDouble(),
        )
    }

    /** 0.7f as 0.7, not as 0.699999988079071. */
    private fun Float.asDouble() = toString().toDouble()
}
