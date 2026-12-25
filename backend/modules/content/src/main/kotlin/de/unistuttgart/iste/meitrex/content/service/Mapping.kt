package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.content.persistence.ContentEntity
import de.unistuttgart.iste.meitrex.content.persistence.ItemEntity
import de.unistuttgart.iste.meitrex.content.persistence.ProgressLogEntity
import de.unistuttgart.iste.meitrex.content.persistence.SectionEntity
import de.unistuttgart.iste.meitrex.content.persistence.SkillEntity
import de.unistuttgart.iste.meitrex.content.persistence.StageEntity
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSetAssessment
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.QuizAssessment
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import de.unistuttgart.iste.meitrex.generated.dto.Stage
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionAssessment
import de.unistuttgart.iste.meitrex.generated.dto.UmlAssessment
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import java.util.UUID

/** What one user sees of a content. */
class UserView(val progress: UserProgressData, val available: Boolean)

/** Without a [view], fields that depend on the user get a neutral value; the resolvers in `web` replace them. */
fun ContentEntity.toDto(withItems: Boolean, view: UserView? = null): Content {
    val id = id!!
    val metadata = ContentMetadata(name, type, suggestedDate, rewardPoints, chapterId, courseId, tags)
    val progress = view?.progress
        ?: UserProgressData(userId = UUID(0, 0), contentId = id, log = emptyList(), isLearned = false, isDueForReview = false)
    val available = view?.available ?: false
    val assessment = AssessmentMetadata(skillPoints, skillTypes, initialLearningInterval, required)
    val items = if (withItems) items.map { it.toDto() } else emptyList()
    return when (type) {
        ContentType.MEDIA -> MediaContent(id, metadata, progress, progress, available, required)
        ContentType.QUIZ -> QuizAssessment(assessment, id, metadata, progress, progress, items, available, required)
        ContentType.FLASHCARDS -> FlashcardSetAssessment(assessment, id, metadata, progress, progress, items, available, required)
        ContentType.ASSIGNMENT -> AssignmentAssessment(assessment, id, metadata, progress, progress, items, available, required)
        ContentType.SUBMISSION -> SubmissionAssessment(assessment, id, metadata, progress, progress, items, available, required)
        ContentType.UML_EXERCISE -> UmlAssessment(assessment, id, metadata, progress, progress, items, available, required)
    }
}

fun ItemEntity.toDto() = Item(id!!, skills.map { it.toDto() }, bloomLevels)

fun SkillEntity.toDto() = Skill(id!!, name, category, custom)

/** Without a [state], the progress and availability of stages get neutral values. */
fun SectionEntity.toDto(withItems: Boolean, state: CourseState? = null) =
    Section(id!!, courseId, name, chapterId, stages.sortedBy { it.position }.map { it.toDto(withItems, state?.stage(it.id!!)) })

fun StageEntity.toDto(withItems: Boolean, state: StageState? = null): Stage {
    val (required, optional) = contents.partition { it.required }
    return Stage(
        id = id!!,
        position = position,
        requiredContents = required.map { it.toDto(withItems) },
        requiredContentsProgress = state?.requiredProgress ?: 0.0,
        optionalContents = optional.map { it.toDto(withItems) },
        optionalContentsProgress = state?.optionalProgress ?: 0.0,
        isAvailableToBeWorkedOn = state?.available ?: false,
    )
}

fun ProgressLogEntity.toDto() =
    ProgressLogItem(loggedAt, success, correctness, hintsUsed, timeToComplete)
