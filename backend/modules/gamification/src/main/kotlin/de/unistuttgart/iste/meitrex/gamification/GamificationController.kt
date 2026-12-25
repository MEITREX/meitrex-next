package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.contracts.user.displayName
import de.unistuttgart.iste.meitrex.generated.dto.Achievement
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.EquippedItems
import de.unistuttgart.iste.meitrex.generated.dto.GamificationCategory
import de.unistuttgart.iste.meitrex.generated.dto.GamificationCategoryRecommendation
import de.unistuttgart.iste.meitrex.generated.dto.Inventory
import de.unistuttgart.iste.meitrex.generated.dto.Leaderboard
import de.unistuttgart.iste.meitrex.generated.dto.Period
import de.unistuttgart.iste.meitrex.generated.dto.PlayerAnswerInput
import de.unistuttgart.iste.meitrex.generated.dto.PlayerHexadScore
import de.unistuttgart.iste.meitrex.generated.dto.QuestSet
import de.unistuttgart.iste.meitrex.generated.dto.RecommendationUserFeedback
import de.unistuttgart.iste.meitrex.generated.dto.User
import de.unistuttgart.iste.meitrex.generated.dto.UserItem
import de.unistuttgart.iste.meitrex.generated.dto.UserItemComplete
import de.unistuttgart.iste.meitrex.generated.dto.WidgetSettings
import de.unistuttgart.iste.meitrex.generated.dto.WidgetSettingsInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MissingGlobalPermissionsException
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireGlobalPermission
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * What users see of others, their level, items, equipped decorations and completed achievements, is limited to people they
 * share a course with, see [ProfileAccess]. Everything else is for the user themselves.
 */
@Controller
class GamificationController(
    private val levels: LevelService,
    private val achievements: AchievementService,
    private val streaks: LoginStreakService,
    private val quests: QuestService,
    private val leaderboards: LeaderboardService,
    private val users: UserApi,
    private val profiles: ProfileAccess,
) {
    /** Empty for users the current one shares no course with. */
    @QueryMapping
    fun getUser(@Argument userID: UUID, @ContextValue currentUser: LoggedInUser): List<User> {
        if (profiles.visibleTo(currentUser, listOf(userID)).isEmpty()) return emptyList()
        return levels.users(mapOf(userID to users.publicUserInfos(listOf(userID)).firstOrNull()?.displayName)).values.toList()
    }

    @QueryMapping
    fun achievementsByCourseId(@Argument courseId: UUID, @ContextValue currentUser: LoggedInUser): List<Achievement> {
        currentUser.requireAccessToCourse(courseId)
        return achievements.inCourse(currentUser.id, courseId)
    }

    @QueryMapping
    fun achievementsByUserId(@Argument userId: UUID?, @ContextValue currentUser: LoggedInUser): List<Achievement> =
        if (userId == null || userId == currentUser.id) {
            achievements.ofUser(currentUser.id)
        } else {
            achievements.completedBy(userId) { currentUser.hasAccessToCourse(it) }
        }

    @MutationMapping
    fun loginUser(@Argument courseId: UUID?, @ContextValue currentUser: LoggedInUser): UUID {
        if (courseId == null) throw InvalidInputException("The course is missing.")
        currentUser.requireAccessToCourse(courseId)
        streaks.login(currentUser.id, courseId)
        return currentUser.id
    }

    @BatchMapping(typeName = "Course")
    fun dailyQuests(courses: List<Course>, @ContextValue currentUser: LoggedInUser): Map<Course, QuestSet> {
        val accessible = courses.map { it.id }.filter { currentUser.hasAccessToCourse(it) }
        val byCourse = quests.daily(currentUser.id, accessible)
        return courses.associateWith { byCourse[it.id] ?: QuestSet(derivedId("no-quests", it.id), "", LocalDate.now(), emptyList(), 1.0) }
    }

    @QueryMapping
    fun getWeeklyCourseLeaderboards(@Argument courseID: UUID, @Argument date: String, @ContextValue currentUser: LoggedInUser) =
        leaderboards(courseID, date, Period.WEEKLY, currentUser)

    @QueryMapping
    fun getMonthlyCourseLeaderboards(@Argument courseID: UUID, @Argument date: String, @ContextValue currentUser: LoggedInUser) =
        leaderboards(courseID, date, Period.MONTHLY, currentUser)

    @QueryMapping
    fun getAllTimeCourseLeaderboards(@Argument courseID: UUID, @Argument date: String, @ContextValue currentUser: LoggedInUser) =
        leaderboards(courseID, date, Period.ALL_TIME, currentUser)

    private fun leaderboards(courseId: UUID, date: String, period: Period, currentUser: LoggedInUser): List<Leaderboard> {
        currentUser.requireAccessToCourse(courseId)
        val from = try {
            LocalDate.parse(date)
        } catch (_: DateTimeParseException) {
            throw InvalidInputException("\"$date\" is not a date.")
        }
        return leaderboards.find(courseId, from, period)
    }
}

@Controller
class ItemController(private val items: ItemService) {
    @QueryMapping
    fun itemsByUserId(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): List<UserItem> =
        items.inventories(listOf(userId), currentUser).single().items

    @QueryMapping
    fun inventoryForUser(@ContextValue currentUser: LoggedInUser): Inventory = items.inventory(currentUser.id)

    @QueryMapping
    fun inventoriesForUsers(@Argument userIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<Inventory> =
        items.inventories(userIds, currentUser)

    @QueryMapping
    fun equippedItems(@Argument userIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<EquippedItems> =
        items.equipped(userIds, currentUser)

    @MutationMapping
    fun buyItem(@Argument itemId: UUID, @ContextValue currentUser: LoggedInUser): Inventory = items.buy(currentUser.id, itemId)

    @MutationMapping
    fun equipItem(@Argument itemId: UUID, @ContextValue currentUser: LoggedInUser): Inventory = items.equip(currentUser.id, itemId)

    @MutationMapping
    fun unequipItem(@Argument itemId: UUID, @ContextValue currentUser: LoggedInUser): Inventory = items.unequip(currentUser.id, itemId)

    @MutationMapping
    fun lotteryRun(@ContextValue currentUser: LoggedInUser): UserItemComplete = items.playLottery(currentUser.id)

    /** Lets super users give themselves an item, to try things out. */
    @MutationMapping
    fun itemReward(@Argument itemId: UUID, @ContextValue currentUser: LoggedInUser): Inventory {
        currentUser.requireGlobalPermission()
        return items.grantItem(currentUser.id, itemId)
    }

    /** Lets super users give themselves coins, to try things out. */
    @MutationMapping
    fun currencyReward(@Argument points: Int, @ContextValue currentUser: LoggedInUser): Inventory {
        currentUser.requireGlobalPermission()
        return items.grantCoins(currentUser.id, points)
    }
}

@Controller
class AdaptivityController(
    private val playerTypes: PlayerTypeService,
    private val recommendations: RecommendationService,
    private val tutor: TutorWidgetService,
) {
    @QueryMapping
    fun getPlayerHexadScoreById(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): PlayerHexadScore {
        currentUser.requireSelf(userId)
        return playerTypes.score(userId)
    }

    @QueryMapping("PlayerHexadScoreExists")
    fun playerHexadScoreExists(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): Boolean {
        currentUser.requireSelf(userId)
        return playerTypes.hasScore(userId)
    }

    @MutationMapping
    fun evaluatePlayerHexadScore(
        @Argument userId: UUID,
        @Argument input: PlayerAnswerInput,
        @ContextValue currentUser: LoggedInUser,
    ): PlayerHexadScore {
        currentUser.requireSelf(userId)
        return playerTypes.evaluate(userId, input)
    }

    @BatchMapping(typeName = "Course")
    fun widgetRecommendations(
        courses: List<Course>,
        @ContextValue currentUser: LoggedInUser,
    ): Map<Course, List<GamificationCategoryRecommendation>> {
        val byCourse = recommendations.widgets(currentUser.id, courses.map { it.id }.filter { currentUser.hasAccessToCourse(it) })
        return courses.associateWith { byCourse[it.id].orEmpty() }
    }

    @MutationMapping
    fun sendRecommendationFeedback(
        @Argument category: GamificationCategory,
        @Argument feedback: RecommendationUserFeedback,
        @ContextValue currentUser: LoggedInUser,
    ): Boolean {
        recommendations.giveFeedback(currentUser.id, category, feedback)
        return true
    }

    @QueryMapping
    fun currentUserWidgetSettings(@ContextValue currentUser: LoggedInUser): WidgetSettings = recommendations.settingsOf(currentUser.id)

    @MutationMapping
    fun setCurrentUserWidgetSettings(@Argument settings: WidgetSettingsInput, @ContextValue currentUser: LoggedInUser): WidgetSettings =
        recommendations.changeSettings(currentUser.id, settings)

    @QueryMapping
    fun tutorImmersiveWidgetSpeechContent(@Argument courseId: UUID, @ContextValue currentUser: LoggedInUser): String {
        currentUser.requireAccessToCourse(courseId)
        return tutor.message(currentUser, courseId)
    }

    /** What the survey says about somebody is for nobody else, not even for super users. */
    private fun LoggedInUser.requireSelf(userId: UUID) {
        if (userId != id) throw MissingGlobalPermissionsException()
    }
}
