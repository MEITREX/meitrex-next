package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.content.persistence.ContentEntity
import de.unistuttgart.iste.meitrex.content.persistence.ContentRepository
import de.unistuttgart.iste.meitrex.generated.dto.SkillType
import de.unistuttgart.iste.meitrex.generated.dto.Suggestion
import de.unistuttgart.iste.meitrex.generated.dto.SuggestionType
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

/** One use of `Course.suggestions`. */
data class SuggestionKey(val userId: UUID, val courseId: UUID, val amount: Int, val skillTypes: Set<SkillType>)

/**
 * Suggests contents in stages that are available to the user and new or due for review: required before optional ones,
 * then by days left until the suggested or next learn date, then new before repeated ones, then by reward points.
 * With skill types, only assessments of one of these types.
 */
@Service
@Transactional(readOnly = true)
class SuggestionService(private val contents: ContentRepository, private val progress: ProgressService) {
    fun inChapters(userId: UUID, chapterIds: Collection<UUID>, amount: Int, skillTypes: Collection<SkillType>): List<Suggestion> =
        candidates(userId, contents.findByChapters(chapterIds)).best(amount, skillTypes)

    /** The number of queries does not depend on the number of courses. */
    fun inCourses(keys: Collection<SuggestionKey>): Map<SuggestionKey, List<Suggestion>> =
        keys.groupBy { it.userId }.flatMap { (userId, ofUser) ->
            val byCourse = candidates(userId, contents.findByCourses(ofUser.map { it.courseId }.toSet())).groupBy { it.content.courseId }
            ofUser.map { it to byCourse[it.courseId].orEmpty().best(it.amount, it.skillTypes) }
        }.toMap()

    private fun candidates(userId: UUID, contents: List<ContentEntity>): List<Candidate> {
        val inStages = contents.filter { it.stage != null }
        val states = progress.courseStates(userId, inStages.map { it.courseId }.toSet())
        val available = inStages.filter { states.getValue(it.courseId).isAvailable(it.id!!) }
        val progressOf = progress.userProgress(userId, available.map { it.id!! })
        val now = OffsetDateTime.now()

        return available.map { Candidate(it, progressOf.getValue(it.id!!), now) }
            .filter { !it.progress.isLearned || it.progress.isDueForReview }
    }

    private fun List<Candidate>.best(amount: Int, skillTypes: Collection<SkillType>): List<Suggestion> =
        filter { candidate -> skillTypes.isEmpty() || candidate.content.skillTypes.any { it in skillTypes } }
            .sortedWith(
                compareByDescending<Candidate> { it.content.required }
                    .thenBy { it.daysLeft }
                    .thenBy { it.progress.isLearned }
                    .thenByDescending { it.content.rewardPoints },
            )
            .take(amount.coerceAtLeast(0))
            .map {
                Suggestion(it.content.toDto(withItems = false), if (it.progress.isLearned) SuggestionType.REPETITION else SuggestionType.NEW_CONTENT)
            }

    private class Candidate(val content: ContentEntity, val progress: UserProgressData, now: OffsetDateTime) {
        val daysLeft: Long = Duration.between(now, progress.nextLearnDate ?: content.suggestedDate).toDays()
    }
}
