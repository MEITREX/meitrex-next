package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.generated.dto.Forum
import de.unistuttgart.iste.meitrex.generated.dto.InfoThread
import de.unistuttgart.iste.meitrex.generated.dto.Post
import de.unistuttgart.iste.meitrex.generated.dto.QuestionThread
import de.unistuttgart.iste.meitrex.generated.dto.Thread
import de.unistuttgart.iste.meitrex.generated.dto.ThreadContentReference
import java.util.UUID

// Every mapping takes the user who will see the result, because an anonymous author is shown to nobody else.

/** Without the members: only GraphQL resolves them. */
fun ForumEntity.toDto(threads: List<ThreadEntity>, viewer: UUID) = Forum(
    id = id!!, courseId = courseId, userIds = emptyList(), staff = emptyList(), threads = threads.map { it.toDto(viewer) },
)

fun PostEntity.shownAuthor(viewer: UUID): UUID = pseudonym?.takeIf { authorId != viewer } ?: authorId

fun PostEntity.toDto(viewer: UUID): Post = toDtoWithoutReference(viewer).copy(
    reference = referenceId?.let { id -> thread.posts.find { it.id == id } }?.toDtoWithoutReference(viewer),
)

private fun PostEntity.toDtoWithoutReference(viewer: UUID) = Post(
    id = id!!,
    content = content,
    creationTime = createdAt,
    authorId = shownAuthor(viewer),
    anonymous = pseudonym != null,
    edited = edited,
    reference = null,
    upvotedByUsers = votes.filterValues { it }.keys.toList(),
    downvotedByUsers = votes.filterValues { !it }.keys.toList(),
)

fun ThreadEntity.contentReference(): ThreadContentReference? = contentId?.let { ThreadContentReference(it, id!!, timeStampSeconds, pageNumber) }

fun ThreadEntity.toDto(viewer: UUID): Thread = if (kind == ThreadKind.QUESTION) toQuestionThread(viewer) else toInfoThread(viewer)

fun ThreadEntity.toQuestionThread(viewer: UUID) = QuestionThread(
    id = id!!,
    creatorId = openingPost.shownAuthor(viewer),
    anonymous = openingPost.pseudonym != null,
    creationTime = createdAt,
    title = title,
    question = openingPost.toDto(viewer),
    selectedAnswer = posts.find { it.id == selectedAnswerId }?.toDto(viewer),
    posts = replies.map { it.toDto(viewer) },
    numberOfPosts = replies.size,
    threadContentReference = contentReference(),
)

fun ThreadEntity.toInfoThread(viewer: UUID) = InfoThread(
    id = id!!,
    creatorId = openingPost.shownAuthor(viewer),
    anonymous = openingPost.pseudonym != null,
    creationTime = createdAt,
    title = title,
    info = openingPost.toDto(viewer),
    posts = replies.map { it.toDto(viewer) },
    numberOfPosts = replies.size,
    threadContentReference = contentReference(),
)
