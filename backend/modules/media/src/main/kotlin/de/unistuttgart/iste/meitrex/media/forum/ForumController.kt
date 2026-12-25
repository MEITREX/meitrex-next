package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Forum
import de.unistuttgart.iste.meitrex.generated.dto.ForumStaffMember
import de.unistuttgart.iste.meitrex.generated.dto.InputInfoThread
import de.unistuttgart.iste.meitrex.generated.dto.InputPost
import de.unistuttgart.iste.meitrex.generated.dto.InputQuestionThread
import de.unistuttgart.iste.meitrex.generated.dto.InputThreadContentReference
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID

/** [ForumService] checks what the user may do. */
@Controller
class ForumController(private val service: ForumService) {
    @QueryMapping
    fun forum(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = service.forum(id, currentUser)

    @QueryMapping
    fun forumByCourseId(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = service.forumOfCourse(id, currentUser)

    @QueryMapping
    fun thread(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = service.thread(id, currentUser)

    @QueryMapping
    fun threadsByContentId(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = service.threadsOfContent(id, currentUser)

    @QueryMapping
    fun openQuestionByCourseId(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = service.openQuestions(id, currentUser)

    @QueryMapping
    fun forumActivity(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = service.latestActivity(id, currentUser)

    @QueryMapping
    fun forumActivityByUserId(@ContextValue currentUser: LoggedInUser) = service.activityOf(currentUser.id, currentUser)

    @QueryMapping
    fun otherUserForumActivityByUserId(@Argument otherUserId: UUID, @ContextValue currentUser: LoggedInUser) =
        service.activityOf(otherUserId, currentUser)

    @SchemaMapping
    fun userIds(forum: Forum): List<UUID> = service.mentionable(forum.courseId)

    @SchemaMapping
    fun staff(forum: Forum): List<ForumStaffMember> = service.staff(forum.courseId)

    @MutationMapping
    fun createQuestionThread(@Argument thread: InputQuestionThread, @ContextValue currentUser: LoggedInUser) =
        service.createQuestion(thread.forumId, thread.title, thread.question, thread.threadContentReference, currentUser)

    @MutationMapping
    fun createInfoThread(@Argument thread: InputInfoThread, @ContextValue currentUser: LoggedInUser) =
        service.createInfo(thread.forumId, thread.title, thread.info, thread.threadContentReference, currentUser)

    @MutationMapping
    fun addPost(@Argument post: InputPost, @ContextValue currentUser: LoggedInUser) = service.addPost(post, currentUser)

    @MutationMapping
    fun updatePost(@Argument post: InputPost, @ContextValue currentUser: LoggedInUser) = service.updatePost(post, currentUser)

    @MutationMapping
    fun upvotePost(@Argument postId: UUID, @ContextValue currentUser: LoggedInUser) = service.vote(postId, up = true, currentUser)

    @MutationMapping
    fun downvotePost(@Argument postId: UUID, @ContextValue currentUser: LoggedInUser) = service.vote(postId, up = false, currentUser)

    @MutationMapping
    fun deletePost(@Argument postId: UUID, @ContextValue currentUser: LoggedInUser) = service.deletePost(postId, currentUser)

    @MutationMapping
    fun deleteThread(@Argument threadId: UUID, @ContextValue currentUser: LoggedInUser) = service.deleteThread(threadId, currentUser)

    @MutationMapping
    fun addThreadToContent(@Argument threadContentReference: InputThreadContentReference, @ContextValue currentUser: LoggedInUser) =
        with(threadContentReference) { service.setContent(threadId, contentId, timeStampSeconds, pageNumber, currentUser) }

    @MutationMapping
    fun selectAnswer(@Argument postId: UUID, @ContextValue currentUser: LoggedInUser) = service.selectAnswer(postId, currentUser)
}
