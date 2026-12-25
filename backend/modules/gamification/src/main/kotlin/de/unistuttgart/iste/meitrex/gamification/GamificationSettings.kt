package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.generated.dto.Period
import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.DecimalSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.MultiChoiceSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.TextSetting
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

private fun switch(key: String, label: String, description: String, perCourse: Boolean) =
    BooleanSetting("gamification.${key}enabled", label, description, default = true, overridableInCourse = perCourse, public = true, globalOffWins = true)

val GAMIFICATION = switch(
    "", "Gamification",
    "Master switch. Off means that nothing is awarded and every gamification feature disappears; existing data is kept.", perCourse = true,
)

/** The kinds of gamification an administrator can switch on and off. */
enum class Feature(val label: String, val switch: BooleanSetting, val requires: Feature? = null) {
    XP("Experience points", switch("xp.", "Experience points and levels", "Users collect experience points and rise in level.", true)),
    ACHIEVEMENTS("Achievements", switch("achievements.", "Achievements", "Users complete achievements in each course.", true)),
    QUESTS("Daily quests", switch("quests.", "Daily quests", "Users get new quests in each course every day.", true)),
    LOGIN_STREAKS(
        "Login streaks",
        switch("loginStreaks.", "Login streaks", "Opening a course on consecutive days counts towards achievements.", true),
    ),
    ITEMS(
        "Items and shop",
        switch("items.", "Items, shop and inventory", "Users earn coins, buy items and decorate their profile. Off also stops the lottery.", false),
    ),
    LOTTERY("The lottery", switch("lottery.", "Lottery", "Users spend coins on a random item. Needs items.", false), ITEMS),
    LEADERBOARDS("Leaderboards", switch("leaderboards.", "Leaderboards", "Course members see each other's scores.", true)),
    PLAYER_TYPES(
        "Adaptive gamification",
        switch("playerTypes.", "Player types", "A survey finds each user's player type, and widgets and quests are recommended to match it.", false),
    ),
    TUTOR_WIDGET(
        "The tutor widget",
        switch("tutorWidget.", "Tutor widget", "The tutor mascot greets users with a message about their recent work.", true),
    ),
}

private fun amount(key: String, label: String, default: Int, range: IntRange = 0..1_000_000, public: Boolean = false, description: String = "") =
    IntSetting("gamification.$key", label, description, default, range, public = public)

/** What users get experience points for. */
enum class XpCause(key: String, label: String, default: Int) {
    FORUM_POST("forumPost", "XP for a new forum post", 20),
    ANSWER_ACCEPTED("answerAccepted", "XP for an accepted forum answer", 80),
    ACHIEVEMENT("achievement", "XP for an achievement", 30),
    STAGE("stage", "XP for a completed stage", 20),
    CHAPTER("chapter", "XP for a completed chapter", 200),
    COURSE("course", "XP for a completed course", 500),
    ASSIGNMENT("assignment", "XP for a passed assignment", 80),
    QUIZ_QUESTION("quizQuestion", "XP for each question of a passed quiz", 2),
    FLASHCARD("flashcard", "XP for each learned flashcard", 2),
    SUBMISSION("submission", "XP for a submission and for each of its tasks solved at least by half", 30),
    MEDIA_UNIT("mediaUnit", "XP for each minute of a video or page of a document", 2),
    ;

    val setting = amount("xp.$key", label, default, public = true)
}

val XP_MAX_LEVEL = amount("xp.maxLevel", "Highest level", 40, 1..1000)
val XP_LEVEL_WEIGHT = DecimalSetting(
    "gamification.xp.levelWeight", "Level difficulty", "The higher, the more experience points each level takes.", 600.0, 1.0..1_000_000.0,
)

val SELF_REPORTED_PER_DAY = amount(
    "xp.selfReportedPerDay", "Minutes and pages of media per day that give XP", 500,
    description = "Applies to flashcards as well. Users say themselves what they have understood, so this limits what a day of clicking is worth.",
)
val CONTRIBUTIONS_PER_DAY = amount(
    "contributionsPerDay", "Contributions per day that count", 10, 1..1000,
    description = "Applies to each of these on its own: posts, answers and accepted answers in the forum, questions to the tutor.",
)

val ACHIEVEMENT_COINS = amount("achievements.coins", "Coins for an achievement", 1000)
val ACHIEVEMENT_FOLLOW_UPS = amount(
    "achievements.followUps", "Follow-up achievements", 10, 0..10,
    description = "How often a completed achievement is followed by one that takes three times as much.",
)

val QUEST_COUNT = IntSetting("gamification.quests.perDay", "Quests per day", "", 3, 1..10, overridableInCourse = true)
val QUEST_COINS = amount("quests.coins", "Coins for a quest", 200)
val QUEST_STREAK_BONUS = DecimalSetting(
    "gamification.quests.streakBonus", "Quest streak bonus",
    "Added to the reward multiplier for every day in a row on which all quests were completed.", 0.5, 0.0..10.0,
)
val QUEST_MAX_MULTIPLIER = DecimalSetting("gamification.quests.maxMultiplier", "Highest quest reward multiplier", "", 100.0, 1.0..1000.0)

val STARTING_COINS = amount("items.startingCoins", "Coins a new user starts with", 500)
val SUBMISSION_COINS = amount("items.submissionCoins", "Coins for a submission", 500)
val SUBMISSION_ITEM_CHANCE = DecimalSetting(
    "gamification.items.submissionItemChance", "Chance of an item for a submission", "Between 0 and 1.", 0.5, 0.0..1.0,
)
val LOTTERY_PRICE = amount("lottery.price", "Price of a lottery run", 3000, public = true)

val LEADERBOARD_PERIODS = MultiChoiceSetting(
    "gamification.leaderboards.periods", "Leaderboard periods", "Which leaderboards a course has.", Period.entries.toSet(), Period.entries,
    overridableInCourse = true, public = true,
)
val LEADERBOARD_POINTS = amount("leaderboards.points", "Leaderboard points for a perfect first attempt", 100)
val LEADERBOARD_ATTEMPT_DECAY = DecimalSetting(
    "gamification.leaderboards.attemptDecay", "Leaderboard decay per attempt",
    "The points are halved after 1/decay attempts; 0 gives every attempt the same points.", 0.75, 0.0..10.0,
)

val FEEDBACK_MIN_DAYS = amount("playerTypes.feedbackMinDays", "Shortest time between feedback requests in days", 8, 1..365)
val FEEDBACK_MAX_DAYS = amount("playerTypes.feedbackMaxDays", "Longest time between feedback requests in days", 30, 1..365)

val TUTOR_REFRESH_MINUTES = amount(
    "tutorWidget.refreshMinutes", "Shortest time between new tutor messages in minutes", 20,
    description = "A new message is only written after new activity and not more often than this.",
)
val TUTOR_FALLBACK = TextSetting(
    "gamification.tutorWidget.fallback", "Tutor message without AI", "Shown while the AI is off or does not answer.",
    "Let's work on some stuff!", 500, overridableInCourse = true,
)

@Configuration
class GamificationSettings {
    @Bean
    fun gamificationSettingsContribution() = SettingsContribution(
        GAMIFICATION,
        *Feature.entries.map { it.switch }.toTypedArray(),
        *XpCause.entries.map { it.setting }.toTypedArray(),
        XP_MAX_LEVEL, XP_LEVEL_WEIGHT, SELF_REPORTED_PER_DAY, CONTRIBUTIONS_PER_DAY,
        ACHIEVEMENT_COINS, ACHIEVEMENT_FOLLOW_UPS,
        QUEST_COUNT, QUEST_COINS, QUEST_STREAK_BONUS, QUEST_MAX_MULTIPLIER,
        STARTING_COINS, SUBMISSION_COINS, SUBMISSION_ITEM_CHANCE, LOTTERY_PRICE,
        LEADERBOARD_PERIODS, LEADERBOARD_POINTS, LEADERBOARD_ATTEMPT_DECAY,
        FEEDBACK_MIN_DAYS, FEEDBACK_MAX_DAYS,
        TUTOR_REFRESH_MINUTES, TUTOR_FALLBACK,
    )
}
