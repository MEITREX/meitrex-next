package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.LockModeType
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.util.UUID
import de.unistuttgart.iste.meitrex.generated.dto.User as UserDto

/** What a user has collected over all courses. */
@Entity
@Table(name = "player", schema = "gamification")
class PlayerEntity(
    @Id
    @Column(name = "user_id")
    override val id: UUID,
    var xp: Int,
    var coins: Int,
) : WithId<UUID>

interface PlayerRepository : MeitrexRepository<PlayerEntity, UUID> {
    @Modifying
    @Query(nativeQuery = true, value = "insert into gamification.player (user_id, xp, coins) values (:userId, 0, :coins) on conflict do nothing")
    fun insertIfMissing(userId: UUID, coins: Int): Int

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PlayerEntity p where p.id = :userId")
    fun lock(userId: UUID): PlayerEntity

    @Modifying
    @Query(
        nativeQuery = true,
        value = "insert into gamification.processed_event (user_id, event, course_id) values (:userId, :event, :courseId) on conflict do nothing",
    )
    fun insertProcessed(userId: UUID, event: String, courseId: UUID?): Int

    @Query(nativeQuery = true, value = "select amount from gamification.daily_amount where user_id = :userId and kind = :kind and day = :day")
    fun amountOn(day: LocalDate, userId: UUID, kind: String): Int?

    @Modifying
    @Query(
        nativeQuery = true,
        value = """insert into gamification.daily_amount (user_id, kind, day, amount) values (:userId, :kind, :day, :amount)
                   on conflict (user_id, kind) do update set day = excluded.day, amount = excluded.amount""",
    )
    fun setAmountOn(day: LocalDate, userId: UUID, kind: String, amount: Int): Int

    @Query(nativeQuery = true, value = "select score from gamification.quiz_best where user_id = :userId and content_id = :contentId")
    fun bestScore(userId: UUID, contentId: UUID): Double?

    @Modifying
    @Query(
        nativeQuery = true,
        value = """insert into gamification.quiz_best (user_id, content_id, course_id, score) values (:userId, :contentId, :courseId, :score)
                   on conflict (user_id, content_id) do update set score = excluded.score""",
    )
    fun setBestScore(userId: UUID, contentId: UUID, courseId: UUID, score: Double): Int
}

/** What is limited per day, because users can do it as often as they like. */
enum class Daily { POST, ANSWER, ANSWER_ACCEPTED, TUTOR_QUESTION, MEDIA_UNIT, FLASHCARD }

@Service
@Transactional(propagation = Propagation.MANDATORY)
class Players(
    private val repository: PlayerRepository,
    private val items: PlayerItemRepository,
    private val catalogue: ItemCatalogue,
    private val features: Features,
    private val settings: SettingsService,
    private val courses: CourseApi,
) {
    /**
     * Whether the user gets something for what they do with the contents of the course. Those who teach it do not: they know
     * the solutions, could add as many chapters as they like and grade themselves, and what they collect counts everywhere.
     */
    fun earnsIn(player: PlayerEntity, courseId: UUID): Boolean =
        courses.membershipsOfUser(player.id).none { it.courseId == courseId && it.role != UserRoleInCourse.STUDENT }

    /**
     * The user's row, locked until the transaction ends. Everything that changes the gamification state of a user starts
     * here, so that concurrent requests and events of one user follow one another.
     */
    fun lock(userId: UUID): PlayerEntity {
        if (repository.insertIfMissing(userId, settings.get(STARTING_COINS)) == 1) {
            items.saveAll(catalogue.defaults.map { PlayerItemEntity(userId, it.id, equipped = true) })
        }
        return repository.lock(userId)
    }

    /** False if [event] has already been counted for the user. Rolls back with the transaction. */
    fun isFirst(player: PlayerEntity, event: String, courseId: UUID?): Boolean = repository.insertProcessed(player.id, event, courseId) == 1

    /** As much of [wanted] as is left of the [limit] for today, which is used up by it. */
    fun takeToday(player: PlayerEntity, kind: Daily, limit: Int, wanted: Int = 1): Int {
        val today = LocalDate.now()
        val used = repository.amountOn(today, player.id, kind.name) ?: 0
        val taken = wanted.coerceAtMost(limit - used).coerceAtLeast(0)
        if (taken > 0) repository.setAmountOn(today, player.id, kind.name, used + taken)
        return taken
    }

    /** Remembers the best [score] for a quiz and returns the best one before, null for the first. */
    fun improveBest(player: PlayerEntity, contentId: UUID, courseId: UUID, score: Double): Double? {
        val before = repository.bestScore(player.id, contentId)
        if (before == null || score > before) repository.setBestScore(player.id, contentId, courseId, score)
        return before
    }

    fun addXp(player: PlayerEntity, cause: XpCause, courseId: UUID? = null, times: Int = 1) {
        if (features.isOn(Feature.XP, courseId)) player.xp = plus(player.xp, settings.get(cause.setting).toLong() * times)
    }

    fun addCoins(player: PlayerEntity, amount: Int) {
        if (features.isOn(Feature.ITEMS)) player.coins = plus(player.coins, amount.toLong())
    }

    private fun plus(value: Int, amount: Long) = (value + amount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

@Service
class LevelService(
    private val players: PlayerRepository,
    private val features: Features,
    private val settings: SettingsService,
) {
    /** [names] maps the ids of all users asked for to a name to show. */
    @Transactional(readOnly = true)
    fun users(names: Map<UUID, String?>): Map<UUID, UserDto> {
        val curve = LevelCurve(settings.get(XP_MAX_LEVEL), settings.get(XP_LEVEL_WEIGHT))
        val visible = if (features.isOn(Feature.XP)) names.keys - features.optedOut(names.keys) else emptySet()
        val xpByUser = players.findAllById(visible).associate { it.id to it.xp }
        return names.mapValues { (id, name) ->
            val xp = xpByUser[id] ?: 0
            // the client caches objects by id, so this one must differ from the ids of UserInfo and PublicUserInfo
            UserDto(
                id = derivedId("player", id),
                refUserID = id,
                name = name,
                xpValue = xp,
                requiredXP = curve.missingToNextLevel(xp),
                exceedingXP = xp - curve.threshold(curve.level(xp)),
                level = curve.level(xp),
            )
        }
    }
}

/** An id that is always the same for the same parts, for things that are computed instead of stored. */
fun derivedId(vararg parts: Any): UUID = UUID.nameUUIDFromBytes(parts.joinToString(":").toByteArray())
