package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.gamification.UserContentApi
import de.unistuttgart.iste.meitrex.contracts.skilllevel.SkillLevelApi
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.GamificationCategory
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevels
import org.springframework.stereotype.Component
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.random.Random

data class QuestDraft(val name: String, val goal: Goal, val description: String = goal.describe())

/** Makes up quests that fit what the user should do next. */
@Component
class QuestGenerator(
    private val contents: UserContentApi,
    private val skillLevels: SkillLevelApi,
    private val recommendations: RecommendationService,
    private val leaderboards: LeaderboardService,
    private val features: Features,
) {
    private enum class Kind { EXERCISE, LEARNING, SKILL_LEVEL, SPECIALTY }

    /** May return fewer than [count] if there is not enough to do. [adaptive] makes them follow the user's player type. */
    fun generate(userId: UUID, courseId: UUID, count: Int, adaptive: Boolean): List<QuestDraft> {
        val all = contents.contentsOfCourse(courseId, userId)
        val now = OffsetDateTime.now()
        val open = all.filter { it.isAvailableToBeWorkedOn && it.metadata.suggestedDate.isBefore(now) }.sortedBy { it.metadata.suggestedDate }
        val quests = mutableListOf<QuestDraft>()
        // every kind gets several chances, because some may have nothing to offer
        for (kind in List(maxOf(2, count)) { Kind.entries.shuffled() }.flatten()) {
            if (quests.size == count) break
            val unused = open.filter { content -> quests.none { it.goal.targetId == content.id } }
            quests += when (kind) {
                Kind.EXERCISE -> exercise(unused.filterIsInstance<Assessment>(), now)
                Kind.LEARNING -> learning(unused.filterIsInstance<MediaContent>())
                Kind.SKILL_LEVEL -> skill(userId, all.filterIsInstance<Assessment>(), unused.filterIsInstance<Assessment>())
                Kind.SPECIALTY -> specialty(userId, courseId, quests.map { it.goal.type }, adaptive)
            } ?: continue
        }
        return quests
    }

    /** Failed before new before due for repetition, required before optional. */
    private fun exercise(assessments: List<Assessment>, now: OffsetDateTime): QuestDraft? {
        val byStatus = assessments.groupBy { assessment ->
            val latest = latest(assessment)
            when {
                latest == null -> Status.NEW
                !latest.success -> Status.FAILED
                assessment.userProgressData.nextLearnDate?.isBefore(now) == true -> Status.DUE
                else -> Status.PASSED
            } to assessment.required
        }
        val groups = EXERCISE_ORDER.map { key ->
            val group = byStatus[key].orEmpty()
            if (key.first == Status.DUE) group.sortedBy { it.userProgressData.nextLearnDate } else group
        }
        return pick(groups)?.let { completeContent("Daily Exercise", it) }
    }

    private enum class Status { FAILED, NEW, DUE, PASSED }

    private fun learning(media: List<MediaContent>): QuestDraft? {
        val (required, optional) = media.filter { !it.userProgressData.isLearned }.partition { it.required }
        return pick(listOf(required.ifEmpty { optional }))?.let { completeContent("Daily Learning", it) }
    }

    /** An assessment for one of the user's weaker skills, at the lowest level of Bloom's taxonomy that needs work. */
    private fun skill(userId: UUID, all: List<Assessment>, usable: List<Assessment>): QuestDraft? {
        val skills = usable.flatMap { it.items }.flatMap { it.associatedSkills }.map { it.id }.distinct()
        if (skills.isEmpty()) return null
        val levels = skillLevels.skillLevels(userId, skills)
        val levelsWithExercises = skills.associateWith { skill -> BloomLevel.entries.filter { level -> all.any { it.trains(skill, level) } } }
        fun value(skill: UUID, level: BloomLevel) = levels[skill].valueOf(level)

        val candidates = skills.filter { levelsWithExercises.getValue(it).isNotEmpty() }.toMutableList()
        while (candidates.isNotEmpty()) {
            val skill = weightedRandom(candidates) { 1 - levelsWithExercises.getValue(it).map { level -> value(it, level) }.average() }
            val level = levelsWithExercises.getValue(skill).find { value(skill, it) < SKILL_IS_GOOD }
            val exercises = usable.filter { level != null && it.trains(skill, level) }
            if (exercises.isNotEmpty()) {
                val exercise = weightedRandom(exercises) { 1 - (latest(it)?.correctness ?: 0.0) }
                return completeContent("Honing your skills in ${exercise.metadata.name}", exercise)
            }
            candidates -= skill
        }
        return null
    }

    private fun Assessment.trains(skill: UUID, level: BloomLevel) =
        items.any { item -> level in item.associatedBloomLevels && item.associatedSkills.any { it.id == skill } }

    private fun SkillLevels?.valueOf(level: BloomLevel): Double = when (level) {
        BloomLevel.REMEMBER -> this?.remember
        BloomLevel.UNDERSTAND -> this?.understand
        BloomLevel.APPLY -> this?.apply
        BloomLevel.ANALYZE -> this?.analyze
        BloomLevel.EVALUATE -> this?.evaluate
        BloomLevel.CREATE -> this?.create
    }?.value ?: 0.0

    /** Something other than learning, chosen by what kind of gamification suits the user. */
    private fun specialty(userId: UUID, courseId: UUID, used: List<GoalType>, adaptive: Boolean): QuestDraft? {
        val possible = SPECIALTIES.filterValues { (_, type) -> type !in used && features.allow(type, courseId) }
            .filterValues { (_, type) -> type != GoalType.RANK_UP || !leaderboards.isFirstEverywhere(userId, courseId) }
            .mapNotNull { (category, specialty) ->
                val (name, type) = specialty
                (if (type == GoalType.STAGE) stage(name, userId, courseId) else QuestDraft(name, Goal(type)))?.let { category to it }
            }.toMap()
        return recommendations.next(userId, courseId, RecommendationPurpose.DAILY_QUEST, possible.keys, adaptive)?.let { possible[it] }
    }

    private fun stage(name: String, userId: UUID, courseId: UUID): QuestDraft? =
        contents.sectionsOfCourse(courseId, userId)
            .flatMap { section -> section.stages.map { section to it } }
            .filter { (_, stage) -> stage.isAvailableToBeWorkedOn && stage.requiredContentsProgress < 100 }
            .randomOrNull()
            ?.let { (section, stage) ->
                QuestDraft(
                    name, Goal(GoalType.STAGE, targetId = stage.id),
                    "Complete the ${stage.position + 1}. stage in section \"${section.name}\".",
                )
            }

    private fun completeContent(questName: String, content: Content): QuestDraft {
        val name = "'${content.metadata.name}'"
        val description = when (content.metadata.type) {
            ContentType.MEDIA -> "Read/watch the lecture $name."
            ContentType.QUIZ -> "Complete the quiz $name."
            ContentType.ASSIGNMENT -> "Complete the assignment $name."
            ContentType.FLASHCARDS -> "Complete the flashcard set $name."
            ContentType.SUBMISSION -> "Complete the submission $name."
            else -> "Complete the content $name."
        }
        return QuestDraft(questName, Goal(GoalType.CONTENT, targetId = content.id), description)
    }

    private fun latest(content: Content): ProgressLogItem? = content.userProgressData.log.filterNotNull().maxByOrNull { it.timestamp }

    /** Mostly the first element of the first group, but sometimes a later one, so that quests are not predictable. */
    private fun <T : Any> pick(groups: List<List<T>>): T? {
        val filled = groups.filter { it.isNotEmpty() }
        val group = filled.firstOrNull { takeIt() } ?: return filled.firstOrNull()?.first()
        return group.firstOrNull { takeIt() } ?: group.last()
    }

    private fun takeIt() = Random.nextDouble() < PICK_PROBABILITY

    private companion object {
        const val PICK_PROBABILITY = 0.8
        const val SKILL_IS_GOOD = 0.8

        val EXERCISE_ORDER = listOf(
            Status.FAILED to true, Status.NEW to true, Status.FAILED to false, Status.NEW to false, Status.DUE to true, Status.DUE to false,
        )

        val SPECIALTIES = mapOf(
            GamificationCategory.ALTRUISM to ("Help out some fellow learners" to GoalType.FORUM_ANSWERS),
            GamificationCategory.ASSISTANCE to ("Stop it! Get some help!" to GoalType.TUTOR_QUESTIONS),
            GamificationCategory.CUSTOMIZATION to ("Put on some fresh clothes" to GoalType.ITEM_EQUIPPED),
            GamificationCategory.INCENTIVE to ("Collect 'em all!" to GoalType.ITEMS_RECEIVED),
            GamificationCategory.PROGRESSION to ("Get stuff done" to GoalType.STAGE),
            GamificationCategory.RISK_REWARD to ("Gotta hit gold!" to GoalType.LOTTERY_RUNS),
            GamificationCategory.SOCIALIZATION to ("Socialization Quest" to GoalType.RANK_UP),
        )
    }
}
