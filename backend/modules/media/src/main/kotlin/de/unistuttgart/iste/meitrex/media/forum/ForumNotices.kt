package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationsWithdrawnEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Tells people about posts that concern them: who is mentioned, who has started the thread, and whose answer it replies to.
 * Each hears of a post at most once, and nobody of their own. The others in the thread hear nothing, or a lively one would
 * disturb them all.
 *
 * No notification says who wrote the post: it would have to keep the secret of anonymous authors, and follow a new nickname
 * or the deletion of an account. The module `notification` leaves out who cannot open the course any more.
 */
@Component
class ForumNotices(private val jdbc: JdbcClient, private val settings: SettingsService, private val events: DomainEvents) {
    /**
     * [post] is new or was edited, and is stored already. [mentionable]: those of whom the author may know that they are in the
     * course. A mention of anybody else has no effect, and the author does not learn of it.
     */
    fun posted(post: PostEntity, mentionable: () -> Collection<UUID>) {
        val told = toldAbout(post)
        val answered = answeredBy(post)
        val mentioned = mentionedIn(post.content).let { if (it.isEmpty()) it else it intersect mentionable().toSet() } - told
        // somebody could mention others and others again by editing
        val room = settings.get(MediaSettings.MAX_MENTIONS, post.thread.forum.courseId) - (told - answered).size
        tell(post, mentioned = mentioned.take(room.coerceAtLeast(0)).toSet(), answered = answered - told)
    }

    private fun tell(post: PostEntity, mentioned: Set<UUID>, answered: Set<UUID>) {
        fun Set<UUID>.others() = (this - post.authorId - DELETED_USER).toList()
        val (toMention, toAnswer) = mentioned.others() to (answered - mentioned).others()
        remember(post, toMention + toAnswer)
        fun answer(userIds: List<UUID>) = notification(post, userIds, ServerSource.REPLY, "New answer", "# new answers")
        if (toMention.isNotEmpty()) {
            val mention = notification(post, toMention, ServerSource.MENTION, "You were mentioned", "You were mentioned # times")
            // whoever wants to hear only of answers gets this one as an answer
            events.publish(mention.copy(otherwise = (answered intersect mentioned).others().ifEmpty { null }?.let(::answer)))
        }
        if (toAnswer.isNotEmpty()) events.publish(answer(toAnswer))
    }

    /** [by] has chosen the answer. */
    fun accepted(answer: PostEntity, by: UUID) {
        if (answer.authorId == by || answer.authorId == DELETED_USER) return
        events.publish(notification(answer, listOf(answer.authorId), ServerSource.REPLY, "Your answer was accepted", null).copy(mergeKey = null))
    }

    fun notAcceptedAnyMore(answerId: UUID, authorId: UUID) = events.publish(NotificationsWithdrawnEvent(listOf(answerId), listOf(authorId)))

    fun deleted(postIds: List<UUID>) = events.publish(NotificationsWithdrawnEvent(postIds))

    private fun answeredBy(post: PostEntity): Set<UUID> {
        if (post.opening) return emptySet()
        val repliesTo = post.referenceId?.let { id -> post.thread.posts.find { it.id == id } }
        return setOfNotNull(post.thread.openingPost.authorId, repliesTo?.authorId)
    }

    private fun notification(post: PostEntity, userIds: List<UUID>, source: ServerSource, title: String, mergedTitle: String?): NotificationEvent {
        val thread = post.thread
        val courseId = thread.forum.courseId
        return NotificationEvent(
            courseId, userIds, source, "$title: ${thread.title}",
            link = "/courses/$courseId/forum/${thread.id}" + if (post.opening) "" else "#post-${post.id}",
            message = "", objectId = post.id, mergeKey = thread.id, mergedTitle = mergedTitle?.let { "$it: ${thread.title}" },
        )
    }

    private fun toldAbout(post: PostEntity): Set<UUID> =
        jdbc.sql("select user_id from media.forum_notice where post_id = ?").param(post.id).query(UUID::class.java).set().filterNotNull().toSet()

    private fun remember(post: PostEntity, userIds: List<UUID>) {
        if (userIds.isEmpty()) return
        jdbc.sql("insert into media.forum_notice (post_id, user_id) select :post, unnest(cast(:users as uuid[])) on conflict do nothing")
            .param("post", post.id).param("users", userIds.joinToString(",", "{", "}")).update()
    }
}
