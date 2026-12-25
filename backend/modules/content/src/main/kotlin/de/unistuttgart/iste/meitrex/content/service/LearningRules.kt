package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.generated.dto.CompositeProgressInformation
import java.util.UUID
import kotlin.math.roundToInt

data class ContentState(
    val id: UUID,
    val chapterId: UUID,
    val courseId: UUID,
    val stageId: UUID?,
    /** Only meaningful together with [stageId]. */
    val required: Boolean,
    /** The user has finished the content successfully at least once. */
    val learned: Boolean,
)

data class StagePosition(val id: UUID, val sectionId: UUID, val chapterId: UUID, val courseId: UUID, val position: Int)

data class StageState(val requiredProgress: Double, val optionalProgress: Double, val available: Boolean)

/** What one user has learned in one course, and what that opens to them. */
class CourseState(
    private val contents: List<ContentState>,
    stages: List<StagePosition>,
    stagesInOrder: Boolean,
    /** Chapters that have not started for this user. */
    private val closedChapters: Set<UUID> = emptySet(),
) {
    private val byId = contents.associateBy { it.id }
    private val byStage = contents.filter { it.stageId != null }.groupBy { it.stageId }
    private val openStages: Set<UUID> = stages.filter { it.chapterId !in closedChapters }.let { started ->
        if (stagesInOrder) {
            started.groupBy { it.sectionId }.values.flatMap { section -> openStages(section.sortedBy { it.position }) }.toSet()
        } else {
            started.map { it.id }.toSet()
        }
    }

    /** A stage is open if the nearest stage before it that requires anything is finished. */
    private fun openStages(section: List<StagePosition>): List<UUID> {
        val open = mutableListOf<UUID>()
        var isOpen = true
        for (stage in section) {
            if (isOpen) open += stage.id
            val required = requiredIn(stage.id)
            if (required.isNotEmpty()) isOpen = required.all { it.learned }
        }
        return open
    }

    private fun requiredIn(stageId: UUID) = byStage[stageId].orEmpty().filter { it.required }

    fun stage(stageId: UUID): StageState {
        val (required, optional) = byStage[stageId].orEmpty().partition { it.required }
        return StageState(required.progress().progress, optional.progress().progress, stageId in openStages)
    }

    /** What the user has learned stays available, even if a later change to the course locked its stage or chapter. */
    private fun isAvailable(content: ContentState): Boolean =
        content.learned || content.chapterId !in closedChapters && (content.stageId == null || content.stageId in openStages)

    fun isAvailable(contentId: UUID): Boolean = byId[contentId]?.let { isAvailable(it) } ?: false

    fun availableContentIds(): List<UUID> = contents.filter { isAvailable(it) }.map { it.id }

    fun progress(): CompositeProgressInformation = contents.progress()

    fun progressOfChapter(chapterId: UUID): CompositeProgressInformation = contents.filter { it.chapterId == chapterId }.progress()
}

fun List<ContentState>.progress(): CompositeProgressInformation {
    val completed = count { it.learned }
    return CompositeProgressInformation(
        progress = if (isEmpty()) 100.0 else completed * 100.0 / size,
        completedContents = completed,
        totalContents = size,
    )
}

val CompositeProgressInformation.isComplete: Boolean get() = completedContents == totalContents

/**
 * Days until a content is due again. A success multiplies the interval by 1 to 2, depending on correctness and less 0.1
 * for each hint; a failure cuts it to half or less. A success rounds to the nearest day, so that short intervals grow too.
 */
fun nextLearningInterval(current: Int, success: Boolean, correctness: Double, hintsUsed: Int, longest: Int): Int {
    val next = if (success) (current * (1 + correctness - hintsUsed.coerceIn(0, 10) * 0.1)).roundToInt() else (current * 0.5 * correctness).toInt()
    return next.coerceIn(1, longest)
}
