package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.content.persistence.ContentRepository
import de.unistuttgart.iste.meitrex.content.persistence.SectionRepository
import de.unistuttgart.iste.meitrex.contracts.ai.CompletedContents
import de.unistuttgart.iste.meitrex.contracts.gamification.UserContentApi
import de.unistuttgart.iste.meitrex.contracts.reward.LearningProgressApi
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Contents and progress as one user sees them, for other modules. Every function takes a fixed number of queries. */
@Service
@Transactional(readOnly = true)
class UserContentService(
    private val contents: ContentRepository,
    private val sections: SectionRepository,
    private val progress: ProgressService,
) : UserContentApi, LearningProgressApi, CompletedContents {
    override fun contentsOfCourse(courseId: UUID, userId: UUID): List<Content> {
        val found = contents.findByCourses(listOf(courseId))
        val state = progress.courseState(userId, courseId)
        val ids = found.map { it.id!! }
        val progressOf = progress.userProgress(userId, ids)
        val logs = progress.logs(userId, ids)
        return found.map {
            val id = it.id!!
            it.toDto(withItems = true, UserView(progressOf.getValue(id).copy(log = logs[id].orEmpty()), state.isAvailable(id)))
        }
    }

    override fun sectionsOfCourse(courseId: UUID, userId: UUID): List<Section> {
        val state = progress.courseState(userId, courseId)
        return sections.findByCourseIdOrderByPosition(courseId).map { it.toDto(withItems = true, state) }
    }

    override fun progressInCourse(courseId: UUID, userIds: Collection<UUID>): Map<UUID, List<UserProgressData>> =
        progress.inCourse(courseId, userIds)

    override fun completedBy(userId: UUID, contentIds: List<UUID>): Set<UUID> =
        contents.progressOf(userId, contentIds).filter { it.lastLearnedAt != null }.map { it.contentId }.toSet()
}
