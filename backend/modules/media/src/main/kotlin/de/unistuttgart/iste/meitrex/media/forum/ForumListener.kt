package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserRenamedEvent
import de.unistuttgart.iste.meitrex.media.hasJoinedAgain
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component

@Component
class ForumListener(
    private val forums: ForumRepository,
    private val threads: ThreadRepository,
    private val posts: PostRepository,
    private val courses: CourseApi,
) {
    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation == CrudOperation.DELETE) forums.deleteByCourseId(event.courseId)
    }

    /** The discussion stays, without the link. */
    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE && event.contentIds.isNotEmpty()) threads.forgetContents(event.contentIds)
    }

    /** The discussions stay, but nobody can see any more who wrote a post, or that two are by the same person. */
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        if (courses.hasJoinedAgain(event)) return
        posts.forgetVotes(event.userId, event.courseId)
        posts.forgetNotices(event.userId, event.courseId)
        posts.handOver(event.userId, DELETED_USER, event.courseId)
        posts.lockAllContaining(event.userId.toString(), event.courseId).forEach { posts.setContent(it.id, withoutMentions(it.content, event.userId)) }
    }

    /** Older posts would tell whose nickname it is. */
    @ApplicationModuleListener
    fun on(event: UserRenamedEvent) =
        posts.lockAllContaining(event.userId.toString(), null).forEach { posts.setContent(it.id, renameMentions(it.content, event.userId, event.name)) }
}
