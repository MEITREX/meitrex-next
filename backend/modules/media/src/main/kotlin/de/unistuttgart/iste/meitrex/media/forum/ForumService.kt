package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivity
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivityEvent
import de.unistuttgart.iste.meitrex.generated.dto.Forum
import de.unistuttgart.iste.meitrex.generated.dto.ForumStaffMember
import de.unistuttgart.iste.meitrex.generated.dto.ForumActivityEntry
import de.unistuttgart.iste.meitrex.generated.dto.InfoThread
import de.unistuttgart.iste.meitrex.generated.dto.InputPost
import de.unistuttgart.iste.meitrex.generated.dto.InputThreadContentReferenceOnCreate
import de.unistuttgart.iste.meitrex.generated.dto.Post
import de.unistuttgart.iste.meitrex.generated.dto.QuestionThread
import de.unistuttgart.iste.meitrex.generated.dto.Thread
import de.unistuttgart.iste.meitrex.generated.dto.ThreadContentReference
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.media.isPerson
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.error.UserFacingException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

class ForumPermissionException(message: String) : RuntimeException(message), UserFacingException

/** Members of a course read and write its forum; authors change their own posts; tutors and administrators may also delete. */
@Service
@Transactional
class ForumService(
    private val forums: ForumRepository,
    private val threads: ThreadRepository,
    private val posts: PostRepository,
    private val text: PostText,
    private val notices: ForumNotices,
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val settings: SettingsService,
    private val events: DomainEvents,
) {
    @Transactional(readOnly = true)
    fun forum(id: UUID, user: LoggedInUser): Forum = forums.getOrThrow(id).also { enter(it.courseId, user) }.toDto(user)

    /** Every course has a forum; it is created when somebody first looks at it. */
    fun forumOfCourse(courseId: UUID, user: LoggedInUser): Forum {
        enter(courseId, user)
        val forum = forums.findByCourseId(courseId) ?: run {
            forums.createIfAbsent(courseId)
            forums.findByCourseId(courseId)!!
        }
        return forum.toDto(user)
    }

    private fun ForumEntity.toDto(user: LoggedInUser) = toDto(threads.findAllByForumIdOrderByCreatedAt(id!!), user.id)

    /** Not all members: students should not learn who else is in the course, nor that somebody has written anonymously. */
    @Transactional(readOnly = true)
    fun mentionable(courseId: UUID): List<UUID> {
        val named = posts.findNamedAuthors(courseId).toSet()
        return courses.membershipsInCourse(courseId).filter { it.role != UserRoleInCourse.STUDENT || it.userId in named }.map { it.userId } - DELETED_USER
    }

    @Transactional(readOnly = true)
    fun staff(courseId: UUID): List<ForumStaffMember> =
        courses.membershipsInCourse(courseId).filter { it.role != UserRoleInCourse.STUDENT }.map { ForumStaffMember(it.userId, it.role) }

    // --- reading ---

    @Transactional(readOnly = true)
    fun thread(id: UUID, user: LoggedInUser): Thread = accessibleThread(id, user).toDto(user.id)

    @Transactional(readOnly = true)
    fun threadsOfContent(contentId: UUID, user: LoggedInUser): List<Thread> {
        val found = threads.findAllByContentId(contentId)
        found.map { it.forum.courseId }.distinct().forEach { user.requireAccessToCourse(it) }
        return found.filter { enabled(it.forum.courseId) }.map { it.toDto(user.id) }
    }

    /** The four questions that most need an answer. */
    @Transactional(readOnly = true)
    fun openQuestions(courseId: UUID, user: LoggedInUser): List<Thread> {
        user.requireAccessToCourse(courseId)
        if (!enabled(courseId)) return emptyList()
        val open = threads.findOpenQuestions(courseId)
        val highestScore = max(1, open.maxOfOrNull { it.openingPost.score } ?: 1)
        return open.sortedByDescending { priority(it, highestScore) }.take(4).map { it.toDto(user.id) }
    }

    /**
     * 60 % age, highest for questions a week old and lower for new and old ones; 40 % votes, from 0.1 to 1 in relation to
     * the best question, close to 0 if there are more votes against it.
     */
    private fun priority(thread: ThreadEntity, highestScore: Int): Double {
        val ageInDays = Duration.between(thread.createdAt, OffsetDateTime.now()).toDays()
        val age = exp(-((ageInDays - 7) / 15.0).pow(2))
        val score = thread.openingPost.score
        val votes = if (score >= 0) 0.1 + 0.9 * score / highestScore else max(0.01, 1 / (1 + 10.0 * score * score))
        return 0.6 * age + 0.4 * votes
    }

    @Transactional(readOnly = true)
    fun latestActivity(courseId: UUID, user: LoggedInUser): List<ForumActivityEntry> {
        user.requireAccessToCourse(courseId)
        return if (enabled(courseId)) posts.findLatest(courseId, Limit.of(4)).toActivity(user) else emptyList()
    }

    /** What [authorId] wrote in courses [user] can see; anonymous posts only if both are the same person. */
    @Transactional(readOnly = true)
    fun activityOf(authorId: UUID, user: LoggedInUser): List<ForumActivityEntry> = (if (authorId == DELETED_USER) emptyList() else posts.findAllByAuthor(authorId))
        .filter { it.pseudonym == null || authorId == user.id }
        .filter { user.hasAccessToCourse(it.thread.forum.courseId) && enabled(it.thread.forum.courseId) }
        .toActivity(user)

    private fun List<PostEntity>.toActivity(user: LoggedInUser): List<ForumActivityEntry> {
        val threadDtos = map { it.thread }.distinct().associateWith { it.toDto(user.id) }
        return map { post ->
            ForumActivityEntry(
                creationTime = post.createdAt,
                thread = threadDtos.getValue(post.thread),
                post = if (post.opening) null else post.toDto(user.id),
                courseId = post.thread.forum.courseId,
            )
        }
    }

    // --- writing ---

    fun createQuestion(forumId: UUID, title: String, question: InputPost, reference: InputThreadContentReferenceOnCreate?, user: LoggedInUser): QuestionThread =
        createThread(forumId, ThreadKind.QUESTION, title, question, reference, user).toQuestionThread(user.id)

    fun createInfo(forumId: UUID, title: String, info: InputPost, reference: InputThreadContentReferenceOnCreate?, user: LoggedInUser): InfoThread =
        createThread(forumId, ThreadKind.INFO, title, info, reference, user).toInfoThread(user.id)

    private fun createThread(
        forumId: UUID,
        kind: ThreadKind,
        title: String,
        opening: InputPost,
        reference: InputThreadContentReferenceOnCreate?,
        user: LoggedInUser,
    ): ThreadEntity {
        val forum = forums.getOrThrow(forumId)
        enter(forum.courseId, user)
        val thread = ThreadEntity(forum, kind, text.title(title, forum.courseId))
        reference?.let { thread.pointTo(it.contentId, it.timeStampSeconds, it.pageNumber) }
        thread.posts += newPost(thread, opening, user, isOpening = true)
        threads.saveAndFlush(thread)
        notices.posted(thread.openingPost) { mentionable(forum.courseId) }
        publishActivity(thread.openingPost, if (kind == ThreadKind.QUESTION) ForumActivity.QUESTION else ForumActivity.THREAD)
        return thread
    }

    fun addPost(input: InputPost, user: LoggedInUser): Post {
        val thread = accessibleThread(input.threadId ?: throw InvalidInputException("The thread is missing."), user)
        input.reference?.let { id -> thread.posts.find { it.id == id } ?: throw MeitrexNotFoundException("Post", id) }
        val post = posts.saveAndFlush(newPost(thread, input, user, isOpening = false))
        thread.posts += post
        notices.posted(post) { mentionable(thread.forum.courseId) }
        // who answers their own question does not help others
        if (thread.kind != ThreadKind.QUESTION) publishActivity(post, ForumActivity.INFO)
        else if (!user.isPerson(thread.openingPost.authorId)) publishActivity(post, ForumActivity.ANSWER)
        return post.toDto(user.id)
    }

    private fun newPost(thread: ThreadEntity, input: InputPost, user: LoggedInUser, isOpening: Boolean): PostEntity {
        val courseId = thread.forum.courseId
        if (input.anonymous && !settings.get(MediaSettings.ANONYMOUS_POSTS, courseId)) {
            throw FeatureDisabledException("Posting anonymously")
        }
        val pseudonym = if (!input.anonymous) null
        else thread.posts.firstNotNullOfOrNull { post -> post.pseudonym.takeIf { user.isPerson(post.authorId) } } ?: UUID.randomUUID()
        return PostEntity(thread, user.id, text.content(input.content, courseId), isOpening, pseudonym, input.reference.takeIf { !isOpening })
    }

    fun updatePost(input: InputPost, user: LoggedInUser): Post {
        val id = input.id ?: throw InvalidInputException("The id of the post is missing.")
        posts.lock(id) // two changes at once must not tell somebody twice
        val post = accessiblePost(id, user)
        if (!user.isPerson(post.authorId)) throw ForumPermissionException("Only the author can change a post.")
        post.content = text.content(input.content, post.thread.forum.courseId)
        post.edited = true
        notices.posted(post) { mentionable(post.thread.forum.courseId) }
        return post.toDto(user.id)
    }

    /** Voting the same way again takes the vote back. */
    fun vote(postId: UUID, up: Boolean, user: LoggedInUser): Post {
        val post = accessiblePost(postId, user)
        if (posts.takeBackVote(postId, user.id, up) == 0) posts.vote(postId, user.id, up)
        return post.toDto(user.id)
    }

    fun deletePost(postId: UUID, user: LoggedInUser): Post {
        val post = accessiblePost(postId, user)
        requireAuthorOrModerator(post, user)
        if (post.opening) throw InvalidInputException("The first post cannot be deleted without its thread.")
        val dto = post.toDto(user.id)
        if (post.thread.selectedAnswerId == postId) post.thread.selectedAnswerId = null
        post.thread.posts.remove(post)
        notices.deleted(listOf(postId))
        return dto
    }

    fun deleteThread(threadId: UUID, user: LoggedInUser): Thread {
        val thread = accessibleThread(threadId, user)
        requireAuthorOrModerator(thread.openingPost, user)
        val dto = thread.toDto(user.id)
        threads.delete(thread)
        notices.deleted(thread.posts.map { it.id!! })
        return dto
    }

    fun setContent(threadId: UUID, contentId: UUID, timeStampSeconds: Int?, pageNumber: Int?, user: LoggedInUser): ThreadContentReference {
        val thread = accessibleThread(threadId, user)
        requireAuthorOrModerator(thread.openingPost, user)
        thread.pointTo(contentId, timeStampSeconds, pageNumber)
        return thread.contentReference()!!
    }

    /** Selecting the selected answer again takes the choice back. */
    fun selectAnswer(postId: UUID, user: LoggedInUser): QuestionThread {
        val answer = accessiblePost(postId, user)
        val thread = answer.thread
        requireAuthorOrModerator(thread.openingPost, user)
        if (thread.kind != ThreadKind.QUESTION || answer.opening) throw InvalidInputException("Only a reply to a question can be its answer.")
        thread.posts.find { it.id == thread.selectedAnswerId }?.let { notices.notAcceptedAnyMore(it.id!!, it.authorId) }
        if (thread.selectedAnswerId == postId) {
            thread.selectedAnswerId = null
        } else {
            thread.selectedAnswerId = postId
            notices.accepted(answer, by = user.id)
            // otherwise one could earn points by answering oneself, or as a tutor by accepting one's own answers
            if (answer.authorId != thread.openingPost.authorId && answer.authorId != user.id) publishActivity(answer, ForumActivity.ANSWER_ACCEPTED)
        }
        return thread.toQuestionThread(user.id)
    }

    private fun ThreadEntity.pointTo(contentId: UUID, timeStampSeconds: Int?, pageNumber: Int?) {
        if (contents.courseIdOfContent(contentId) != forum.courseId) {
            throw InvalidInputException("The content $contentId does not belong to the course ${forum.courseId}.")
        }
        this.contentId = contentId
        this.timeStampSeconds = timeStampSeconds
        this.pageNumber = pageNumber
    }

    /** Not for deleted users, nor for anonymous posts, since the points of the author would show who it is. Each post is rewarded once for each activity. */
    private fun publishActivity(post: PostEntity, activity: ForumActivity) {
        if (post.pseudonym != null || post.authorId == DELETED_USER) return
        val forum = post.thread.forum
        val eventId = UUID.nameUUIDFromBytes("$activity ${post.id!!}".toByteArray())
        events.publish(ForumActivityEvent(post.authorId, forum.id!!, forum.courseId, activity, eventId))
    }

    // --- access ---

    private fun enabled(courseId: UUID) = settings.get(MediaSettings.FORUM_ENABLED, courseId)

    private fun enter(courseId: UUID, user: LoggedInUser) {
        user.requireAccessToCourse(courseId)
        if (!enabled(courseId)) throw FeatureDisabledException("The forum")
    }

    private fun accessibleThread(id: UUID, user: LoggedInUser) = threads.getOrThrow(id).also { enter(it.forum.courseId, user) }

    private fun accessiblePost(id: UUID, user: LoggedInUser) = posts.getOrThrow(id).also { enter(it.thread.forum.courseId, user) }

    private fun requireAuthorOrModerator(post: PostEntity, user: LoggedInUser) {
        if (!user.isPerson(post.authorId) && !user.hasAccessToCourse(post.thread.forum.courseId, UserRoleInCourse.TUTOR)) {
            throw ForumPermissionException("Only the author, tutors and administrators of the course can do this.")
        }
    }
}
