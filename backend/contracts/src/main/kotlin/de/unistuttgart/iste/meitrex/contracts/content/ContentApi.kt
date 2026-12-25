package de.unistuttgart.iste.meitrex.contracts.content

import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.CompositeProgressInformation
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaContentInput
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import java.util.UUID

/**
 * Implemented by the content module. No call checks permissions: that is up to the caller.
 *
 * Contents, sections and stages come without what depends on the user: `userProgressData`, `isAvailableToBeWorkedOn` and
 * the progress of stages hold neutral values. GraphQL answers get the real ones; code uses the functions with a user id.
 */
interface ContentApi {
    /** Result has the order of [ids]; ids without content are left out. */
    fun contentsByIds(ids: List<UUID>): List<Content>

    fun contentsByCourseId(courseId: UUID): List<Content>

    fun contentsByChapterId(chapterId: UUID): List<Content>

    fun courseIdOfContent(contentId: UUID): UUID

    fun sectionsByCourseId(courseId: UUID): List<Section>

    fun itemsByIds(ids: List<UUID>): List<Item>

    fun skillsByCourseId(courseId: UUID): List<Skill>

    fun skillsByChapterIds(chapterIds: List<UUID>): Map<UUID, List<Skill>>

    fun progressOfChapter(chapterId: UUID, userId: UUID): CompositeProgressInformation

    /**
     * Whether the user may work on the content now: its chapter has started (this only holds back students of the course)
     * and the stages before it are finished. What the user has learned stays available.
     */
    fun isAvailableToBeWorkedOn(contentId: UUID, userId: UUID): Boolean

    /** Ids of all contents the user may work on now, over [courseIds]. */
    fun contentIdsAvailableTo(userId: UUID, courseIds: List<UUID>): List<UUID>

    /** Those of [studentIds] who may work on the content now, with few queries however many they are. Empty if the content is gone. */
    fun studentsWhoMayWorkOn(contentId: UUID, studentIds: Collection<UUID>): Set<UUID>

    fun createMediaContent(courseId: UUID, input: CreateMediaContentInput): MediaContent

    /**
     * Creates the content-side half of an assessment. The module owning the assessment type calls this in the
     * transaction in which it stores its own half, so that both exist or neither does.
     */
    fun createAssessment(courseId: UUID, input: CreateAssessmentInput): Assessment

    /**
     * Deletes a content of any type with its items and progress; does nothing if it is gone already. The module owning
     * the assessment type calls this in the transaction in which it deletes its own half.
     */
    fun deleteContent(contentId: UUID)

    /** Adds an item (one question, card, task or test) to an assessment and returns it with its id. */
    fun addItem(assessmentId: UUID, input: CreateItemInput): Item

    fun updateItem(assessmentId: UUID, input: ItemInput): Item
}
