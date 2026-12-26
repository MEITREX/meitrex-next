package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationsWithdrawnEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.media.MediaTest
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import java.util.UUID
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ForumNoticesTest : MediaTest() {
    private val course = UUID.randomUUID()
    private val author = userInCourse(course)
    private val other = userInCourse(course)
    private val third = userInCourse(course)
    private val silent = userInCourse(course)
    private val tutor = userInCourse(course, UserRoleInCourse.TUTOR)

    @BeforeEach
    fun members() {
        every { courses.membershipsInCourse(course) } returns listOf(author, other, third, silent, tutor).map { member ->
            mockk<CourseMembership> {
                every { userId } returns member.id
                every { role } returns member.courseMemberships.single().role
            }
        }
    }

    private fun mention(vararg users: LoggedInUser) =
        users.joinToString("") { """<span data-type="mention" class="mention" data-id="${it.id}" data-label="x">@x</span>""" }

    private fun ask(user: LoggedInUser = author, text: String = "Why?", anonymous: Boolean = false): Pair<UUID, UUID> {
        val forum = user.run("""{ forumByCourseId(id: "$course") { id } }""").id("forumByCourseId.id")
        val created = user.run(
            """mutation(${'$'}thread: InputQuestionThread!) { createQuestionThread(thread: ${'$'}thread) { id question { id } } }""",
            "thread" to mapOf("forumId" to "$forum", "title" to "Heaps", "question" to mapOf("content" to "<p>$text</p>", "anonymous" to anonymous)),
        )
        return created.id("createQuestionThread.id") to created.id("createQuestionThread.question.id")
    }

    private fun answer(thread: UUID, user: LoggedInUser = other, text: String = "Because.", reference: UUID? = null, anonymous: Boolean = false) = user.run(
        """mutation(${'$'}post: InputPost!) { addPost(post: ${'$'}post) { id } }""",
        "post" to mapOf("threadId" to "$thread", "content" to "<p>$text</p>", "anonymous" to anonymous, "reference" to reference?.toString()),
    ).id("addPost.id")

    private val update = """mutation(${'$'}post: InputPost!) { updatePost(post: ${'$'}post) { id } }"""

    private fun edit(post: UUID, user: LoggedInUser, text: String) =
        user.run(update, "post" to mapOf("id" to "$post", "content" to "<p>$text</p>")).id("updatePost.id")

    private fun select(post: UUID, user: LoggedInUser) = user.run("""mutation { selectAnswer(postId: "$post") { id } }""").id("selectAnswer.id")

    private fun all() = events.of<NotificationEvent>().toList()

    /** What [action] makes people hear. */
    private fun told(action: () -> Unit): List<Pair<ServerSource, Set<UUID>>> {
        val before = all().size
        action()
        return all().drop(before).map { it.serverSource to it.userIds.toSet() }
    }

    private fun mentioned(vararg users: LoggedInUser) = ServerSource.MENTION to users.map { it.id }.toSet()
    private fun answered(vararg users: LoggedInUser) = ServerSource.REPLY to users.map { it.id }.toSet()

    @Test
    fun `an answer is told to who asked and to whose answer it replies to, not to the others`() {
        val (thread, _) = ask()
        assertThat(all()).isEmpty()
        lateinit var first: UUID
        assertThat(told { first = answer(thread, other) }).containsExactly(answered(author))
        with(all().single()) {
            assertThat(title).isEqualTo("New answer: Heaps")
            assertThat(mergedTitle).isEqualTo("# new answers: Heaps")
            assertThat(link).isEqualTo("/courses/$course/forum/$thread#post-$first")
            assertThat(listOf(courseId, objectId, mergeKey)).containsExactly(course, first, thread)
        }
        assertThat(told { answer(thread, third) }).containsExactly(answered(author))
        assertThat(told { answer(thread, third, reference = first) }).containsExactly(answered(author, other))
        assertThat(told { answer(thread, author, reference = first) }).containsExactly(answered(other))
        assertThat(told { answer(thread, author) }).isEmpty()
    }

    @Test
    fun `mentions work in questions and answers, and win over the answer`() {
        lateinit var ids: Pair<UUID, UUID>
        assertThat(told { ids = ask(text = mention(tutor, author)) }).containsExactly(mentioned(tutor))
        val (thread, question) = ids
        with(all().single()) {
            assertThat(title).isEqualTo("You were mentioned: Heaps")
            assertThat(link).isEqualTo("/courses/$course/forum/$thread")
            assertThat(objectId).isEqualTo(question)
            assertThat(otherwise).isNull()
        }
        assertThat(told { answer(thread, other, mention(author, tutor)) }).containsExactly(mentioned(author, tutor))
        val otherwise = all().last().otherwise!!
        assertThat(otherwise.serverSource to otherwise.userIds.toSet()).isEqualTo(answered(author))
        assertThat(told { answer(thread, other, mention(tutor)) }).containsExactlyInAnyOrder(mentioned(tutor), answered(author))
    }

    @Test
    fun `an edit tells only those it mentions for the first time`() {
        val (thread, question) = ask()
        val post = answer(thread, other, mention(tutor))
        answer(thread, third)
        assertThat(told { edit(post, other, "Because of " + mention(tutor)) }).isEmpty()
        assertThat(told { edit(post, other, mention(tutor, third)) }).containsExactly(mentioned(third))
        assertThat(told { edit(post, other, "Nobody") }).isEmpty()
        assertThat(told { edit(post, other, mention(tutor, third, author)) }).describedAs("the author knows of the answer").isEmpty()
        assertThat(told { edit(question, author, mention(other)) }).containsExactly(mentioned(other))
    }

    @Test
    fun `mentions of people whom the author cannot know have no effect`() {
        val outsider = userInCourse(UUID.randomUUID())
        val broken = """<span data-type="mention" class="mention" data-id="nobody">@x</span>"""
        assertThat(told { ask(text = "Hi " + mention(silent, outsider) + broken) }).isEmpty()
    }

    @Test
    fun `a post can mention only some, also by editing`() {
        change(MediaSettings.MAX_MENTIONS, 2)
        val (thread, _) = ask()
        listOf(other, third).forEach { answer(thread, it) }
        val post = answer(thread, author, mention(other, third))
        val tooMany = mapOf("id" to "$post", "content" to mention(other, third, tutor))
        assertThat(author.errorOf(update, "post" to tooMany)).isEqualTo("LIMIT_REACHED")
        assertThat(told { edit(post, author, mention(tutor)) }).describedAs("two were told already").isEmpty()
        assertThat(told { answer(thread, author, mention(tutor, tutor, tutor)) }).containsExactly(mentioned(tutor))
        change(MediaSettings.MAX_MENTIONS, 0)
        assertThat(told { answer(thread, author, "Hi") }).isEmpty()
        assertThat(author.errorOf(update, "post" to mapOf("id" to "$post", "content" to mention(tutor)))).isEqualTo("LIMIT_REACHED")
    }

    @Test
    fun `nothing reveals an anonymous author`() {
        change(MediaSettings.ANONYMOUS_POSTS, true)
        val (thread, _) = ask(anonymous = true, text = mention(tutor))
        val pseudonym = other.run("""{ thread(id: "$thread") { creatorId } }""").id("thread.creatorId")
        answer(thread, author, mention(tutor), anonymous = true)
        for (event in all()) {
            assertThat(event.userIds).containsExactly(tutor.id)
            assertThat(event.toString()).doesNotContain(author.id.toString(), pseudonym.toString(), author.userName, author.nickname)
        }
        assertThat(all()).hasSize(2)
        // they hear of answers themselves, and nobody can mention them
        assertThat(told { answer(thread, other) }).containsExactly(answered(author))
        assertThat(told { answer(thread, other, mention(author)) }).containsExactly(answered(author))
    }

    @Test
    fun `an accepted answer is told to who wrote it, until it is accepted no more`() {
        val (thread, _) = ask()
        val (first, second, own) = listOf(answer(thread, other), answer(thread, third), answer(thread, author))
        assertThat(told { select(first, author) }).containsExactly(answered(other))
        with(all().last()) {
            assertThat(title).isEqualTo("Your answer was accepted: Heaps")
            assertThat(link).endsWith("#post-$first")
            assertThat(mergeKey).isNull()
        }
        assertThat(told { select(second, tutor) }).containsExactly(answered(third))
        assertThat(told { select(second, author) }).isEmpty()
        assertThat(events.of<NotificationsWithdrawnEvent>().map { it.objectIds to it.userIds })
            .containsExactly(listOf(first) to listOf(other.id), listOf(second) to listOf(third.id))
        assertThat(told { select(own, author) }).isEmpty()
    }

    @Test
    fun `deleted posts take their notifications along`() {
        val (thread, question) = ask()
        val (first, second) = List(2) { answer(thread, other) }
        other.run("""mutation { deletePost(postId: "$first") { id } }""").id("deletePost.id")
        author.run("""mutation { deleteThread(threadId: "$thread") { id } }""").id("deleteThread.id")
        val withdrawn = events.of<NotificationsWithdrawnEvent>().toList()
        assertThat(withdrawn.map { it.objectIds.toSet() }).containsExactly(setOf(first), setOf(question, second))
        assertThat(withdrawn.map { it.userIds }).containsOnlyNulls()
        assertThat(count("forum_notice")).isZero()
    }
}
