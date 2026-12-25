package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@ModuleTest
class ItemsTest(@Autowired val catalogue: ItemCatalogue) : GamificationTest() {
    private fun item(type: ItemType, predicate: (CatalogueItem) -> Boolean = { true }) =
        catalogue.items.first { it.type == type && it.inShop && predicate(it) }

    private val fields = "{ unspentPoints items { itemId unlocked equipped unlockedTime } }"

    private fun change(mutation: String, item: CatalogueItem) = run("""mutation { $mutation(itemId: "${item.id}") $fields }""").path("$mutation.items").listOf<Item>()

    private fun buy(item: CatalogueItem) = """mutation { buyItem(itemId: "${item.id}") { userId } }"""

    data class Item(val itemId: UUID, val unlocked: Boolean, val equipped: Boolean)

    private fun items() = run("{ inventoryForUser $fields }").path("inventoryForUser.items").listOf<Item>()

    private fun List<Item>.owned() = filter { it.unlocked }.map { it.itemId }

    private fun List<Item>.equipped() = filter { it.equipped }.map { it.itemId }

    @Test
    fun `everybody starts with some coins and the default items`() {
        assertThat(coins()).isEqualTo(500)
        assertThat(items()).hasSize(81)
        assertThat(items().owned()).containsExactlyInAnyOrderElementsOf(catalogue.defaults.map { it.id })
        assertThat(items().equipped()).hasSize(2)
    }

    @Test
    fun `buying costs coins, once`() {
        val picture = item(ItemType.PROFILE_PICTURE)
        giveCoins(picture.cost + 10)
        assertThat(change("buyItem", picture).owned()).contains(picture.id)
        assertFailsWithCode(buy(picture), "ALREADY_OWNED")
        assertThat(coins()).isEqualTo(10)
    }

    @Test
    fun `nobody buys without coins or what is not for sale`() {
        assertFailsWithCode(buy(item(ItemType.TUTOR)), "NOT_ENOUGH_COINS")
        assertThat(items().owned()).hasSize(2)
        assertThat(coins()).isEqualTo(500)
        giveCoins(100_000)
        val hidden = catalogue.items.first { !it.inShop }
        assertFails("""mutation { buyItem(itemId: "${hidden.id}") { userId } }""", "InvalidInputException")
    }

    @Test
    fun `one item per slot is equipped and themes share a slot`() {
        giveCoins(1_000_000)
        val colour = item(ItemType.COLOR_THEME)
        val pattern = item(ItemType.PATTERN_THEME)
        val tutor = item(ItemType.TUTOR)
        listOf(colour, pattern, tutor).forEach { change("buyItem", it) }
        change("equipItem", colour)
        change("equipItem", pattern)
        assertThat(change("equipItem", tutor).equipped()).contains(pattern.id, tutor.id).doesNotContain(colour.id).hasSize(3)
        assertThat(change("unequipItem", pattern).equipped()).doesNotContain(pattern.id)
        assertThat(change("unequipItem", tutor).equipped()).contains(tutor.id)
    }

    @Test
    fun `an item somebody does not own cannot be equipped`() {
        val tutor = item(ItemType.TUTOR)
        assertThat(change("equipItem", tutor).equipped()).doesNotContain(tutor.id).hasSize(2)
    }

    private val lottery = "mutation { lotteryRun { id sold sellCompensation rarity url } }"

    @Test
    fun `the lottery takes its price and gives an item`() {
        giveCoins(3000)
        val id = run(lottery).path("lotteryRun.id").entity(UUID::class.java).get()
        assertThat(catalogue[id]!!.inLottery).isTrue()
        assertThat(items().owned()).contains(id).hasSize(3)
        assertThat(coins()).isZero()
        assertFailsWithCode(lottery, "NOT_ENOUGH_COINS")
        assertThat(coins()).isZero()
    }

    @Test
    fun `drawing an item again gives its value`() {
        giveCoins(3000)
        catalogue.items.forEach {
            jdbc.update("insert into gamification.player_item values (gen_random_uuid(), ?, ?, false, now()) on conflict do nothing", student.id, it.id)
        }
        val run = run(lottery)
        run.path("lotteryRun.sold").entity(Boolean::class.java).isEqualTo(true)
        assertThat(coins()).isEqualTo(run.path("lotteryRun.sellCompensation").entity(Int::class.java).get())
    }

    @Test
    fun `concurrent runs and purchases never spend the same coins twice`() {
        set(ACHIEVEMENT_COINS, 0)
        giveCoins(9000)
        jdbc.update("delete from gamification.player_item")
        val picture = item(ItemType.PROFILE_PICTURE) { it.cost == 5000 }
        val pool = Executors.newFixedThreadPool(8)
        val tasks = List(4) { Callable { run(buy(picture)).errors().satisfy { assertThat(it).allMatch { error -> error.extensions["code"] == "ALREADY_OWNED" } } } } +
            List(4) { Callable { run("""mutation { equipItem(itemId: "${picture.id}") { userId } }""").errors().verify() } }
        pool.invokeAll(tasks).forEach { it.get() }
        assertThat(coins()).isEqualTo(4000)
        val drawn = pool.invokeAll(
            List(8) {
                Callable {
                    var refused = false
                    val run = run(lottery).errors().satisfy { refused = it.isNotEmpty() }
                    if (refused) null else run.path("lotteryRun").entity(Map::class.java).get()
                }
            },
        ).mapNotNull { it.get() }
        pool.shutdown()
        assertThat(drawn).isNotEmpty()
        assertThat(coins()).isEqualTo(4000 - 3000 * drawn.size + drawn.filter { it["sold"] == true }.sumOf { it["sellCompensation"] as Int })
        assertThat(jdbc.queryForObject("select count(*) from gamification.player_item where item_id = ?", Int::class.java, picture.id)).isEqualTo(1)
    }

    @Test
    fun `an item has another id for every user`() {
        val others = List(2) { userInCourse(courseId) }
        members += others.map { it.id }
        val ids = run("""{ inventoriesForUsers(userIds: ["${others[0].id}", "${others[1].id}"]) { items { id } } }""")
            .path("inventoriesForUsers[*].items[*].id").entityList(UUID::class.java).get()
        assertThat(ids).hasSize(2 * 81).doesNotHaveDuplicates()
        fun mine() = run("{ inventoryForUser { items { id } } }").path("inventoryForUser.items[*].id").entityList(UUID::class.java).get()
        val before = mine()
        giveCoins(1000)
        assertThat(mine()).isEqualTo(before)
    }

    data class Equipped(val userId: UUID, val profilePictureId: UUID?, val profilePictureFrameId: UUID?, val themeId: UUID?, val tutorId: UUID?)

    private var viewer = userInCourse(courseId)

    private fun equipped(vararg userIds: UUID): List<Equipped> =
        run("{ equippedItems(userIds: [${userIds.joinToString { "\"$it\"" }}]) { userId profilePictureId profilePictureFrameId themeId tutorId } }", viewer)
            .path("equippedItems").listOf<Equipped>()

    @Test
    fun `members of a course see what others have equipped`() {
        val newcomer = UUID.randomUUID()
        members += newcomer
        val (picture, tutor) = listOf(ItemType.PROFILE_PICTURE, ItemType.TUTOR).map { type -> catalogue.defaults.single { it.type == type }.id }
        giveCoins(1_000_000)
        val pattern = item(ItemType.PATTERN_THEME)
        val frame = item(ItemType.PROFILE_PICTURE_FRAME)
        listOf(pattern, frame).forEach { change("buyItem", it); change("equipItem", it) }
        run("""mutation { unequipItem(itemId: "$picture") { userId } }""").errors().verify()
        assertThat(equipped(newcomer, student.id, newcomer))
            .containsExactly(Equipped(newcomer, picture, null, null, tutor), Equipped(student.id, null, frame.id, pattern.id, tutor))
        viewer = userInCourse(UUID.randomUUID())
        assertThat(equipped(student.id)).describedAs("no course in common").containsExactly(Equipped(student.id, null, null, null, null))
        viewer = userInCourse(courseId)
        choices[student.id] = Gamification.ALL_GAMIFICATION_DISABLED
        assertThat(equipped(student.id)).containsExactly(Equipped(student.id, null, null, null, null))
        switchOff(Feature.ITEMS)
        assertThat(equipped(newcomer)).containsExactly(Equipped(newcomer, null, null, null, null))
        assertThat(equipped()).isEmpty()
    }

    @Test
    fun `a hundred users can be asked for at once and no more`() {
        members += List(100) { UUID.randomUUID() }
        assertThat(equipped(*members.takeLast(100).toTypedArray())).hasSize(100)
        verify(exactly = 1) { userApi.settings(any()) }
        val tooMany = List(101) { "\"${UUID.randomUUID()}\"" }
        for (query in listOf("equippedItems", "inventoriesForUsers")) assertFails("{ $query(userIds: $tooMany) { userId } }", "InvalidInputException")
    }

    @Test
    fun `others see items but not coins or times, and only if they share a course`() {
        giveCoins(700)
        fun times(user: LoggedInUser) = run("""{ itemsByUserId(userId: "${student.id}") { unlockedTime } }""", user)
            .path("itemsByUserId").entityList(Map::class.java).get().map { it["unlockedTime"] }
        val mate = userInCourse(courseId)
        run("""{ inventoriesForUsers(userIds: ["${student.id}"]) $fields }""", mate).path("inventoriesForUsers[0].unspentPoints")
            .entity(Int::class.java).isEqualTo(0)
        assertThat(times(mate)).hasSize(81).containsOnlyNulls()
        assertThat(times(student).filterNotNull()).hasSameSizeAs(catalogue.defaults)
        assertThat(times(superUser())).hasSize(81)
        for (stranger in listOf(testUser(), userInCourse(UUID.randomUUID()))) {
            assertThat(times(stranger)).isEmpty()
            run("""{ getUser(userID: "${student.id}") { name } }""", stranger).path("getUser").entityList(Any::class.java).hasSize(0)
        }
        run("""{ getUser(userID: "${student.id}") { name } }""", mate).path("getUser").entityList(Any::class.java).hasSize(1)
    }

    @Test
    fun `playing and dressing up is paid once, however many courses there are`() {
        val courses = listOf(courseId) + List(3) { UUID.randomUUID() }
        every { courseApi.membershipsOfUser(student.id, any()) } returns
            courses.map { CourseMembership(student.id, it, UserRoleInCourse.STUDENT, course(it)) }
        every { courseApi.courseById(any()) } answers { course(firstArg()) }
        set(LOTTERY_PRICE, 0)
        set(Feature.QUESTS.switch, false)
        jdbc.update("delete from gamification.player_item") // no item can be drawn twice, or it would be sold
        giveCoins(0)
        catalogue.items.forEach { jdbc.update("insert into gamification.player_item values (gen_random_uuid(), ?, ?, false, now()) on conflict do nothing", student.id, it.id) }
        val sold = List(5) { run(lottery).path("lotteryRun.sellCompensation").entity(Int::class.java).get() }.sum()
        val gambler = """{ achievementsByUserId { name completed } }"""
        assertThat(run(gambler).path("achievementsByUserId").entityList(Map::class.java).get().filter { it["name"] == "Gambler" && it["completed"] == true }).hasSize(4)
        assertThat(coins()).isEqualTo(sold + 1000)
        assertThat(xp()).isEqualTo(30)
    }

    @Test
    fun `equipping an item completes the quest in each course but is paid once a day`() {
        val other = UUID.randomUUID()
        every { courseApi.membershipsOfUser(student.id, any()) } returns
            listOf(courseId, other).map { CourseMembership(student.id, it, UserRoleInCourse.STUDENT, course(it)) }
        giveCoins(0)
        for ((course, reward) in listOf(courseId to 200, other to 300)) {
            val set = UUID.randomUUID()
            jdbc.update("insert into gamification.quest_set values (?, ?, ?, current_date, 1)", set, student.id, course)
            jdbc.update(
                """insert into gamification.quest (id, quest_set_id, position, name, description, goal_type, required_count, reward_points, completed_count)
                   values (gen_random_uuid(), ?, 0, '', '', 'ITEM_EQUIPPED', 1, ?, 0)""", set, reward,
            )
        }
        change("equipItem", catalogue.defaults.first())
        assertThat(jdbc.queryForObject("select count(*) from gamification.quest where completed_at is not null", Int::class.java)).isEqualTo(2)
        assertThat(coins()).isEqualTo(300)
    }

    @Test
    fun `only super users give themselves coins and items`() {
        val item = catalogue.items.first { it.asReward }
        assertFails("mutation { currencyReward(points: 100000) { userId } }", "MissingGlobalPermissionsException")
        assertFails("""mutation { itemReward(itemId: "${item.id}") { userId } }""", "MissingGlobalPermissionsException")
        val admin = superUser()
        run("mutation { currencyReward(points: 100) { unspentPoints } }", admin).path("currencyReward.unspentPoints").entity(Int::class.java).isEqualTo(600)
        val grant = """mutation { itemReward(itemId: "${item.id}") { unspentPoints } }"""
        run(grant, admin).path("itemReward.unspentPoints").entity(Int::class.java).isEqualTo(600)
        run(grant, admin).path("itemReward.unspentPoints").entity(Int::class.java).isEqualTo(600 + item.sellValue)
    }

    @Test
    fun `switched off means empty, refused and kept`() {
        giveCoins(5000)
        switchOff(Feature.ITEMS)
        assertThat(coins()).isZero()
        assertThat(items()).isEmpty()
        assertFails(lottery, "FeatureDisabledException")
        assertFails("""mutation { buyItem(itemId: "${item(ItemType.TUTOR).id}") { userId } }""", "FeatureDisabledException")
        set(Feature.ITEMS.switch, true)
        assertThat(coins()).isEqualTo(5000)
        switchOff(Feature.LOTTERY)
        assertFails(lottery, "FeatureDisabledException")
        assertThat(items()).isNotEmpty()
    }

    @Test
    fun `users opt out for themselves`() {
        choices[student.id] = Gamification.ALL_GAMIFICATION_DISABLED
        assertThat(items()).isEmpty()
        assertFails(lottery, "FeatureDisabledException")
        run("{ inventoryForUser { items { id } } }", testUser()).path("inventoryForUser.items").entityList(Any::class.java).hasSize(81)
    }
}
