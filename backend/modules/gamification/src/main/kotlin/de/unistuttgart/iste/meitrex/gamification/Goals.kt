package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * [countable]: users see how far they are. [feature] must be switched on for users to reach such a goal. Not [perCourse]:
 * the activity belongs to no course and counts in all of them, but it is paid only once.
 */
enum class GoalType(val countable: Boolean, val feature: Feature? = null, val perCourse: Boolean = true) {
    QUIZZES(true),
    FORUM_ANSWERS(true),
    TUTOR_QUESTIONS(true),
    LOGIN_STREAK(true, Feature.LOGIN_STREAKS),
    LOTTERY_RUNS(true, Feature.LOTTERY, perCourse = false),
    ITEMS_RECEIVED(true, Feature.ITEMS, perCourse = false),
    ITEM_EQUIPPED(false, Feature.ITEMS, perCourse = false),
    RANK_UP(false, Feature.LEADERBOARDS),
    FIRST_CHAPTER(false),
    CONTENT(false),
    STAGE(false),
}

/** Something a user did that may bring them closer to a goal of the same type. */
data class Activity(
    val type: GoalType,
    /** The content or stage the user completed. */
    val targetId: UUID? = null,
    /** 0.0 to 1.0. */
    val score: Double = 1.0,
    /** Set where the activity itself says how far the user is, as for login streaks. */
    val total: Int? = null,
    /** The best score the user had before with the same content. Goals this was enough for do not count it again. */
    val previousBest: Double? = null,
)

data class Goal(val type: GoalType, val required: Int = 1, val minimumScore: Double = 0.0, val targetId: UUID? = null) {
    /** The count after [activity], given the [count] so far. */
    fun advance(count: Int, activity: Activity): Int = when {
        activity.type != type || targetId != null && targetId != activity.targetId -> count
        !activity.score.isEnough() || activity.previousBest?.isEnough() == true -> count
        else -> activity.total ?: (count + 1)
    }

    private fun Double.isEnough() = this + ROUNDING >= minimumScore

    /** For goals without a target; quests on contents and stages bring their own text. */
    fun describe(): String = when (type) {
        GoalType.QUIZZES -> "Complete ${amount("quiz", "quizzes")} with a minimum score of ${(minimumScore * 100).toInt()} %."
        GoalType.FORUM_ANSWERS -> "Answer ${amount("question", "questions")} in the forum."
        GoalType.TUTOR_QUESTIONS -> "Ask the tutor ${amount("question", "questions")} related to the course."
        GoalType.LOGIN_STREAK -> if (required == 1) "Log in." else "Log in on $required days in a row."
        GoalType.LOTTERY_RUNS -> "Open ${amount("egg", "eggs")} in the lottery."
        GoalType.ITEMS_RECEIVED -> "Receive ${amount("item", "items")}."
        GoalType.ITEM_EQUIPPED -> "Equip an item."
        GoalType.RANK_UP -> "Move up a rank in any leaderboard of this course."
        GoalType.FIRST_CHAPTER -> "Complete the first chapter."
        GoalType.CONTENT, GoalType.STAGE -> error("$type needs a text of its own")
    }

    private fun amount(one: String, many: String) = if (required == 1) "1 $one" else "$required $many"

    private companion object {
        const val ROUNDING = 1e-6
    }
}

/** Passes what a user did on to achievements and quests. The caller holds the lock on the player. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class GoalService(private val achievements: AchievementService, private val quests: QuestService, private val courses: CourseApi) {
    fun record(player: PlayerEntity, courseId: UUID, activity: Activity) = record(player, listOf(courseId), activity)

    /** For activities that belong to no course and therefore count in each. */
    fun recordInAllCourses(player: PlayerEntity, activity: Activity) =
        record(player, courses.membershipsOfUser(player.id).map { it.courseId }.distinct(), activity)

    private fun record(player: PlayerEntity, courseIds: List<UUID>, activity: Activity) {
        if (courseIds.isEmpty()) return
        achievements.advance(player, courseIds, activity)
        quests.advance(player, courseIds, activity)
    }
}
