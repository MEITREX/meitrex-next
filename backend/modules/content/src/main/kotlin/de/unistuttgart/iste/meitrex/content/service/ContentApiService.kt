package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaContentInput
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import org.springframework.stereotype.Service
import java.util.UUID

/** What the other modules may use. */
@Service
class ContentApiService(
    private val contents: ContentService,
    private val sections: SectionService,
    private val progress: ProgressService,
) : ContentApi {
    override fun contentsByIds(ids: List<UUID>): List<Content> = contents.find(ids, withItems = true).filterNotNull()

    override fun contentsByCourseId(courseId: UUID) = contents.ofCourses(listOf(courseId), withItems = true)[courseId].orEmpty()

    override fun contentsByChapterId(chapterId: UUID) = contents.ofChapters(listOf(chapterId), withItems = true)[chapterId].orEmpty()

    override fun courseIdOfContent(contentId: UUID) = contents.courseIdOf(contentId)

    override fun sectionsByCourseId(courseId: UUID) = sections.ofCourse(courseId)

    override fun itemsByIds(ids: List<UUID>) = contents.itemsByIds(ids)

    override fun skillsByCourseId(courseId: UUID) = contents.skillsOfCourses(listOf(courseId))[courseId].orEmpty()

    override fun skillsByChapterIds(chapterIds: List<UUID>) =
        contents.skillsOfChapters(chapterIds).let { skills -> chapterIds.associateWith { skills[it].orEmpty() } }

    override fun progressOfChapter(chapterId: UUID, userId: UUID) = progress.progressOfChapter(chapterId, userId)

    override fun isAvailableToBeWorkedOn(contentId: UUID, userId: UUID) =
        progress.courseState(userId, contents.courseIdOf(contentId)).isAvailable(contentId)

    override fun contentIdsAvailableTo(userId: UUID, courseIds: List<UUID>) =
        progress.courseStates(userId, courseIds.distinct()).values.flatMap { it.availableContentIds() }

    override fun studentsWhoMayWorkOn(contentId: UUID, studentIds: Collection<UUID>) = progress.studentsWhoMayWorkOn(contentId, studentIds)

    override fun createMediaContent(courseId: UUID, input: CreateMediaContentInput) = contents.createMediaContent(courseId, input)

    override fun createAssessment(courseId: UUID, input: CreateAssessmentInput) = contents.createAssessment(courseId, input)

    override fun deleteContent(contentId: UUID) {
        contents.delete(contentId)
    }

    override fun addItem(assessmentId: UUID, input: CreateItemInput) = contents.addItem(assessmentId, input)

    override fun updateItem(assessmentId: UUID, input: ItemInput) = contents.updateItem(assessmentId, input)
}
