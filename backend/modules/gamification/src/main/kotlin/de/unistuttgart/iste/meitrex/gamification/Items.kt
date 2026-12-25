package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.EquippedItems
import de.unistuttgart.iste.meitrex.generated.dto.Inventory
import de.unistuttgart.iste.meitrex.generated.dto.UserItem
import de.unistuttgart.iste.meitrex.generated.dto.UserItemComplete
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.time.OffsetDateTime
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/** [slot]: only one item per slot can be equipped, and themes of both kinds share one. */
enum class ItemType(val slot: String) {
    COLOR_THEME("theme"),
    PATTERN_THEME("theme"),
    PROFILE_PICTURE("picture"),
    PROFILE_PICTURE_FRAME("frame"),
    TUTOR("tutor"),
}

/** [weight] is the chance to draw an item of this rarity. Every user owns the DEFAULT items from the start. */
enum class Rarity(val weight: Double) { DEFAULT(0.0), COMMON(0.65), UNCOMMON(0.2), RARE(0.12), ULTRA_RARE(0.03) }

/** The images belong to the frontend, which finds them by [id]. */
data class CatalogueItem(
    val id: UUID,
    val type: ItemType,
    val name: String,
    val description: String,
    val rarity: Rarity,
    val cost: Int,
    /** Coins for drawing an item again that the user already has. */
    val sellValue: Int,
    val inLottery: Boolean,
    val asReward: Boolean,
    val inShop: Boolean,
    val foreColor: String? = null,
    val backColor: String? = null,
    val nickname: String? = null,
)

@Component
class ItemCatalogue {
    val items: List<CatalogueItem> = readCatalogue("items")
    val defaults = items.filter { it.rarity == Rarity.DEFAULT }
    private val byId = items.associateBy { it.id }

    operator fun get(id: UUID) = byId[id]
}

inline fun <reified T> readCatalogue(name: String): T =
    ClassPathResource("gamification/$name.json").inputStream.use { jacksonObjectMapper().readValue(it) }

@Entity
@Table(name = "player_item", schema = "gamification")
class PlayerItemEntity(
    val userId: UUID,
    val itemId: UUID,
    var equipped: Boolean = false,
    val obtainedAt: OffsetDateTime = OffsetDateTime.now(),
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID>

interface PlayerItemRepository : MeitrexRepository<PlayerItemEntity, UUID> {
    fun findByUserId(userId: UUID): List<PlayerItemEntity>

    fun findByUserIdIn(userIds: Collection<UUID>): List<PlayerItemEntity>

    fun findByUserIdInAndEquippedTrue(userIds: Collection<UUID>): List<PlayerItemEntity>
}

@Service
@Transactional
class ItemService(
    private val players: Players,
    private val playerRepository: PlayerRepository,
    private val repository: PlayerItemRepository,
    private val catalogue: ItemCatalogue,
    private val goals: GoalService,
    private val features: Features,
    private val settings: SettingsService,
    private val profiles: ProfileAccess,
) {
    @Transactional(readOnly = true)
    fun inventory(userId: UUID): Inventory {
        if (userId !in withItems(setOf(userId))) return Inventory(userId, 0, emptyList())
        val coins = playerRepository.findById(userId).map { it.coins }.orElse(settings.get(STARTING_COINS))
        return Inventory(userId, coins, toDtos(userId, repository.findByUserId(userId).ifEmpty { null }))
    }

    /** What [viewer] may see of others, so without their coins and without the time they got an item. */
    @Transactional(readOnly = true)
    fun inventories(userIds: List<UUID>, viewer: LoggedInUser): List<Inventory> {
        val ids = distinct(userIds)
        val visible = withItems(profiles.visibleTo(viewer, ids))
        val owned = if (visible.isEmpty()) emptyMap() else repository.findByUserIdIn(visible).groupBy { it.userId }
        return ids.map { userId ->
            val items = if (userId in visible) toDtos(userId, owned[userId]) else emptyList()
            Inventory(userId, 0, if (userId == viewer.id) items else items.map { it.copy(unlockedTime = null) })
        }
    }

    private fun distinct(userIds: List<UUID>): List<UUID> = userIds.distinct().also {
        if (it.size > MAX_USERS) throw InvalidInputException("At most $MAX_USERS users can be asked for at once.")
    }

    private fun withItems(userIds: Set<UUID>): Set<UUID> = if (features.isOn(Feature.ITEMS)) userIds - features.optedOut(userIds) else emptySet()

    @Transactional(readOnly = true)
    fun equipped(userIds: List<UUID>, viewer: LoggedInUser): List<EquippedItems> {
        val ids = distinct(userIds)
        val visible = withItems(profiles.visibleTo(viewer, ids))
        val equipped = equippedBy(visible)
        return ids.map { id ->
            val bySlot = equipped[id].orEmpty().associate { it.type.slot to it.id }
            fun inSlotOf(type: ItemType) = bySlot[type.slot]
            EquippedItems(
                userId = id,
                profilePictureId = inSlotOf(ItemType.PROFILE_PICTURE),
                profilePictureFrameId = inSlotOf(ItemType.PROFILE_PICTURE_FRAME),
                themeId = inSlotOf(ItemType.COLOR_THEME),
                tutorId = inSlotOf(ItemType.TUTOR),
            )
        }
    }

    /** There is always a tutor equipped, so users with nothing equipped are those who never did anything. */
    private fun equippedBy(userIds: Set<UUID>): Map<UUID, List<CatalogueItem>> {
        val equipped = if (userIds.isEmpty()) emptyMap() else repository.findByUserIdInAndEquippedTrue(userIds).groupBy { it.userId }
        return userIds.associateWith { equipped[it]?.mapNotNull { item -> catalogue[item.itemId] } ?: catalogue.defaults }
    }

    /** The whole catalogue, with what the user owns marked. Users who never did anything own the default items. */
    private fun toDtos(userId: UUID, owned: List<PlayerItemEntity>?): List<UserItem> {
        val byItem = owned.orEmpty().associateBy { it.itemId }
        return catalogue.items.map { item ->
            val mine = byItem[item.id]
            val given = owned == null && item in catalogue.defaults
            UserItem(
                id = derivedId("item", userId, item.id),
                itemId = item.id,
                uniqueDescription = "",
                equipped = mine?.equipped ?: given,
                unlocked = mine != null || given,
                unlockedTime = mine?.obtainedAt,
            )
        }
    }

    fun equippedTutor(userId: UUID): CatalogueItem? = equippedBy(setOf(userId)).getValue(userId).find { it.type == ItemType.TUTOR }

    fun buy(userId: UUID, itemId: UUID): Inventory {
        features.require(userId, Feature.ITEMS)
        val item = catalogue[itemId] ?: throw MeitrexNotFoundException("Item", itemId)
        if (!item.inShop) throw InvalidInputException("${item.name} is not for sale.")
        val player = players.lock(userId)
        if (owns(userId, itemId)) throw InvalidInputException("You already have ${item.name}.", "ALREADY_OWNED")
        pay(player, item.cost)
        give(player, item)
        return inventory(userId)
    }

    fun equip(userId: UUID, itemId: UUID): Inventory {
        features.require(userId, Feature.ITEMS)
        val player = players.lock(userId)
        val owned = repository.findByUserId(userId)
        owned.find { it.itemId == itemId }?.let { chosen ->
            val slot = catalogue[itemId]?.type?.slot
            owned.filter { catalogue[it.itemId]?.type?.slot == slot }.forEach { it.equipped = it === chosen }
            goals.recordInAllCourses(player, Activity(GoalType.ITEM_EQUIPPED))
        }
        return inventory(userId)
    }

    /** There is always a tutor, so one can only be replaced. */
    fun unequip(userId: UUID, itemId: UUID): Inventory {
        features.require(userId, Feature.ITEMS)
        players.lock(userId)
        if (catalogue[itemId]?.type != ItemType.TUTOR) repository.findByUserId(userId).find { it.itemId == itemId }?.equipped = false
        return inventory(userId)
    }

    fun playLottery(userId: UUID): UserItemComplete {
        features.require(userId, Feature.LOTTERY)
        val player = players.lock(userId)
        pay(player, settings.get(LOTTERY_PRICE))
        val drawn = draw(player) { it.inLottery }
        goals.recordInAllCourses(player, Activity(GoalType.LOTTERY_RUNS))
        return drawn
    }

    private fun pay(player: PlayerEntity, price: Int) {
        if (player.coins < price) {
            val message = "You need %,d coins but have %,d.".format(Locale.ENGLISH, price, player.coins)
            throw InvalidInputException(message, "NOT_ENOUGH_COINS")
        }
        player.coins -= price
    }

    fun rewardSubmission(player: PlayerEntity) {
        if (!features.isOn(Feature.ITEMS)) return
        if (Random.nextDouble() < settings.get(SUBMISSION_ITEM_CHANCE)) draw(player) { it.asReward }
        players.addCoins(player, settings.get(SUBMISSION_COINS))
    }

    fun grantItem(userId: UUID, itemId: UUID): Inventory {
        features.require(userId, Feature.ITEMS)
        val item = catalogue[itemId]?.takeIf { it.asReward } ?: throw InvalidInputException("There is no such item that can be given as a reward.")
        obtain(players.lock(userId), item)
        return inventory(userId)
    }

    fun grantCoins(userId: UUID, coins: Int): Inventory {
        features.require(userId, Feature.ITEMS)
        if (coins < 0) throw InvalidInputException("Coins can only be added.")
        players.addCoins(players.lock(userId), coins)
        return inventory(userId)
    }

    private fun draw(player: PlayerEntity, pool: (CatalogueItem) -> Boolean): UserItemComplete {
        val byRarity = catalogue.items.filter(pool).groupBy { it.rarity }
        val rarity = weightedRandom(byRarity.keys.toList()) { it.weight }
        return obtain(player, byRarity.getValue(rarity).random())
    }

    /** Gives the item, or its value in coins if the user has it. */
    private fun obtain(player: PlayerEntity, item: CatalogueItem): UserItemComplete {
        val existing = repository.findByUserId(player.id).find { it.itemId == item.id }
        val mine = existing ?: give(player, item)
        if (existing != null) players.addCoins(player, item.sellValue)
        return item.toDto(sold = existing != null, unlockedTime = mine.obtainedAt)
    }

    private fun give(player: PlayerEntity, item: CatalogueItem): PlayerItemEntity {
        val given = repository.save(PlayerItemEntity(player.id, item.id))
        goals.recordInAllCourses(player, Activity(GoalType.ITEMS_RECEIVED))
        return given
    }

    private fun owns(userId: UUID, itemId: UUID) = repository.findByUserId(userId).any { it.itemId == itemId }

    private fun CatalogueItem.toDto(sold: Boolean, unlockedTime: OffsetDateTime) = UserItemComplete(
        id = id,
        equipped = false,
        unlocked = true,
        unlockedTime = unlockedTime,
        name = name,
        description = description,
        rarity = rarity.name,
        moneyCost = cost,
        sellCompensation = sellValue,
        obtainableInLottery = inLottery,
        obtainableAsReward = asReward,
        obtainableInShop = inShop,
        foreColor = foreColor,
        backColor = backColor,
        nickname = nickname,
        sold = sold,
    )

    private companion object {
        const val MAX_USERS = 100
    }
}

/** Picks one of [options], which must not be empty, with a probability proportional to its weight. */
fun <T> weightedRandom(options: List<T>, weight: (T) -> Double): T {
    var rest = Random.nextDouble() * options.sumOf(weight)
    return options.firstOrNull { rest -= weight(it); rest < 0 } ?: options.last()
}
