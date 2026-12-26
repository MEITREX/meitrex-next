package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivity
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivityEvent
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.media.MediaTest
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class ForumTest(@Autowired val publisher: DomainEvents) : MediaTest() {
    private val course = UUID.randomUUID()
    private val author = userInCourse(course)
    private val other = userInCourse(course)
    private val tutor = userInCourse(course, UserRoleInCourse.TUTOR)
    private val outsider = userInCourse(UUID.randomUUID())

    private fun forum(user: LoggedInUser = author, courseId: UUID = course): UUID =
        user.run("""{ forumByCourseId(id: "$courseId") { id } }""").id("forumByCourseId.id")

    private fun ask(user: LoggedInUser = author, title: String = "Why?", anonymous: Boolean = false, content: UUID? = null): UUID = user.run(
        """mutation(${'$'}thread: InputQuestionThread!) { createQuestionThread(thread: ${'$'}thread) { id } }""",
        "thread" to mapOf(
            "forumId" to forum(user).toString(), "title" to title, "question" to mapOf("content" to "<p>Why?</p>", "anonymous" to anonymous),
            "threadContentReference" to content?.let { mapOf("contentId" to it.toString(), "pageNumber" to 3) },
        ),
    ).id("createQuestionThread.id")

    private fun postMutation(thread: UUID, reference: UUID? = null, anonymous: Boolean = false, text: String = "<p>Because.</p>") = """
        mutation { addPost(post: {threadId: "$thread", content: "$text", anonymous: $anonymous${reference?.let { ", reference: \"$it\"" }.orEmpty()}})
        { id authorId anonymous content reference { id } } }"""

    private fun answer(thread: UUID, user: LoggedInUser = other, reference: UUID? = null, anonymous: Boolean = false): UUID =
        user.run(postMutation(thread, reference, anonymous)).id("addPost.id")

    private fun thread(id: UUID) = """{ thread(id: "$id") { creatorId anonymous numberOfPosts title posts { id authorId content reference { id } }
        threadContentReference { contentId pageNumber } ... on QuestionThread { question { id content authorId } selectedAnswer { id } } } }"""

    private fun questionPost(thread: UUID) = author.run(thread(thread)).id("thread.question.id")

    @Test
    fun `a course has one forum, made on first use`() {
        assertThat(forum()).isEqualTo(forum(other))
        assertThat(count("forum")).isEqualTo(1)
        for (request in listOf("{ forumByCourseId(id: \"$course\") { id } }", "{ forumByCourseId(id: \"$course\") { userIds } }", "{ forumByCourseId(id: \"$course\") { staff { role } } }",
            "{ forumActivity(id: \"$course\") { creationTime } }",
            "{ openQuestionByCourseId(id: \"$course\") { id } }", "{ forum(id: \"${forum()}\") { id } }")) {
            assertThat(outsider.errorOf(request)).describedAs(request).isEqualTo("NO_ACCESS")
        }
    }

    @Test
    fun `staff and those who write under their name can be mentioned`() {
        change(MediaSettings.ANONYMOUS_POSTS, true)
        val administrator = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
        val (hidden, silent, gone, both) = List(4) { userInCourse(course) }
        val deleted = userInCourse(course)
        val question = ask(author)
        answer(question, other)
        listOf(hidden, both).forEach { answer(question, it, anonymous = true) }
        listOf(gone, both, deleted).forEach { answer(question, it) }
        jdbc.update("update media.forum_post set author_id = ? where author_id = ?", DELETED_USER, deleted.id)
        // what somebody writes in another course does not count here
        val elsewhere = UUID.randomUUID()
        userInCourse(elsewhere, id = silent.id).let { user ->
            user.run("""mutation { createInfoThread(thread: {forumId: "${forum(user, elsewhere)}", title: "x", info: {content: "x"}}) { id } }""").id("createInfoThread.id")
        }

        val members = listOf(author, other, hidden, silent, both, tutor, administrator)
        every { courses.membershipsInCourse(course) } returns members.map { member ->
            mockk<CourseMembership> {
                every { userId } returns member.id
                every { role } returns member.courseMemberships.single().role
            }
        }
        val expected = listOf(author, other, both, tutor, administrator).map { it.id }
        for (reader in listOf(silent, tutor)) {
            assertThat(reader.run("""{ forumByCourseId(id: "$course") { userIds } }""").ids("forumByCourseId.userIds")).isEqualTo(expected)
        }
        assertThat(silent.run("""{ forum(id: "${forum()}") { userIds } }""").ids("forum.userIds")).isEqualTo(expected)
        val staff = silent.run("""{ forumByCourseId(id: "$course") { staff { userId role } } }""")
        assertThat(staff.ids("forumByCourseId.staff[*].userId")).containsExactly(tutor.id, administrator.id)
        assertThat(staff.texts("forumByCourseId.staff[*].role")).containsExactly("TUTOR", "ADMINISTRATOR")
    }

    @Test
    fun `questions are asked, answered and settled`() {
        val thread = ask()
        val first = answer(thread)
        val second = answer(thread, reference = first)
        val shown = other.run(thread(thread))
        assertThat(shown.ids("thread.posts[*].id")).containsExactly(first, second)
        assertThat(shown.id("thread.posts[1].reference.id")).isEqualTo(first)
        assertThat(shown.text("thread.numberOfPosts")).isEqualTo("2")

        val select = """mutation { selectAnswer(postId: "$first") { selectedAnswer { id } } }"""
        assertThat(other.errorOf(select)).isEqualTo("ForumPermissionException")
        assertThat(outsider.errorOf(select)).isEqualTo("NO_ACCESS")
        assertThat(author.run(select).id("selectAnswer.selectedAnswer.id")).isEqualTo(first)
        author.run(select).path("selectAnswer.selectedAnswer").valueIsNull()
        assertThat(author.errorOf("""mutation { selectAnswer(postId: "${questionPost(thread)}") { id } }""")).isEqualTo("InvalidInputException")

        assertThat(events.of<ForumActivityEvent>().map { it.userId to it.activity }).containsExactly(
            author.id to ForumActivity.QUESTION, other.id to ForumActivity.ANSWER, other.id to ForumActivity.ANSWER, other.id to ForumActivity.ANSWER_ACCEPTED,
        )
    }

    @Test
    fun `each accepted answer is rewarded once, and one's own never`() {
        val thread = ask()
        val (own, foreign) = answer(thread, author) to answer(thread, other)
        assertThat(events.of<ForumActivityEvent>().filter { it.activity == ForumActivity.ANSWER }.map { it.userId }).containsExactly(other.id)
        for (post in listOf(own, own, own, foreign, foreign, foreign)) author.run("""mutation { selectAnswer(postId: "$post") { id } }""").id("selectAnswer.id")
        val accepted = events.of<ForumActivityEvent>().filter { it.activity == ForumActivity.ANSWER_ACCEPTED }
        assertThat(accepted.map { it.userId }.toSet()).containsExactly(other.id)
        assertThat(accepted.map { it.eventId }.toSet()).hasSize(1)
        assertThat(events.of<ForumActivityEvent>().map { it.eventId }.toSet()).hasSize(3)

        val ofTutor = answer(thread, tutor)
        val select = """mutation { selectAnswer(postId: "$ofTutor") { id } }"""
        fun rewards() = events.of<ForumActivityEvent>().count { it.activity == ForumActivity.ANSWER_ACCEPTED && it.userId == tutor.id }
        tutor.run(select).id("selectAnswer.id")
        assertThat(rewards()).describedAs("accepted by the tutor who wrote it").isZero()
        repeat(2) { author.run(select).id("selectAnswer.id") }
        assertThat(rewards()).describedAs("accepted by the student who asked").isEqualTo(1)
    }

    @Test
    fun `double clicks do no harm`() {
        val post = answer(ask())
        fun often(mutation: String) = Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            pool.invokeAll(List(8) { Callable { author.run("mutation { $mutation { id } }").errors().verify() } }).forEach { it.get() }
        }
        often("""upvotePost(postId: "$post")""")
        assertThat(count("forum_vote")).isLessThanOrEqualTo(1)
    }

    @Test
    fun `info threads`() {
        val created = author.run("""mutation { createInfoThread(thread: {forumId: "${forum()}", title: "News", info: {content: "<p>x</p>"}}) { id info { content } } }""")
        assertThat(created.text("createInfoThread.info.content")).isEqualTo("<p>x</p>")
        answer(created.id("createInfoThread.id"))
        assertThat(events.of<ForumActivityEvent>().map { it.activity }).containsExactly(ForumActivity.THREAD, ForumActivity.INFO)
    }

    @Test
    fun `only the author changes a post, and it is cleaned again`() {
        val post = answer(ask())
        val update = """mutation { updatePost(post: {id: "$post", content: "<p>New</p><script>x</script>"}) { content edited } }"""
        assertThat(tutor.errorOf(update)).isEqualTo("ForumPermissionException")
        val updated = other.run(update)
        assertThat(updated.text("updatePost.content")).isEqualTo("<p>New</p>")
        assertThat(updated.text("updatePost.edited")).isEqualTo("true")
        assertThat(other.errorOf(postMutation(ask(), text = "<p> </p>"))).isEqualTo("InvalidInputException")
    }

    @Test
    fun `authors and tutors delete, others do not`() {
        val thread = ask()
        val (first, second) = List(2) { answer(thread) }
        author.run("""mutation { selectAnswer(postId: "$first") { id } }""").id("selectAnswer.id")
        fun delete(id: UUID) = """mutation { deletePost(postId: "$id") { id } }"""
        assertThat(author.errorOf(delete(first))).isEqualTo("ForumPermissionException")
        val creatorElsewhere = testUser(realmRoles = setOf(LoggedInUser.RealmRole.COURSE_CREATOR))
        assertThat(creatorElsewhere.errorOf(delete(first))).isEqualTo("NO_ACCESS")
        other.run(delete(first)).id("deletePost.id")
        tutor.run(delete(second)).id("deletePost.id")
        assertThat(author.errorOf(delete(questionPost(thread)))).isEqualTo("InvalidInputException")
        author.run(thread(thread)).path("thread.selectedAnswer").valueIsNull().path("thread.posts").entityList(Any::class.java).hasSize(0)

        answer(thread)
        assertThat(other.errorOf("""mutation { deleteThread(threadId: "$thread") { id } }""")).isEqualTo("ForumPermissionException")
        author.run("""mutation { deleteThread(threadId: "$thread") { id } }""").id("deleteThread.id")
        assertThat(count("forum_post")).isZero()
    }

    @Test
    fun `a vote can be changed and taken back`() {
        val post = answer(ask())
        fun vote(name: String) = author.run("""mutation { $name(postId: "$post") { upvotedByUsers downvotedByUsers } }""")
            .let { it.ids("$name.upvotedByUsers") to it.ids("$name.downvotedByUsers") }
        assertThat(vote("upvotePost")).isEqualTo(listOf(author.id) to emptyList<UUID>())
        assertThat(vote("downvotePost")).isEqualTo(emptyList<UUID>() to listOf(author.id))
        assertThat(vote("downvotePost")).isEqualTo(emptyList<UUID>() to emptyList<UUID>())
        assertThat(outsider.errorOf("""mutation { upvotePost(postId: "$post") { id } }""")).isEqualTo("NO_ACCESS")
    }

    @Test
    fun `anonymous authors are known to nobody but themselves`() {
        assertThat(author.errorOf(postMutation(ask(other), anonymous = true))).isEqualTo("FEATURE_DISABLED")
        change(MediaSettings.ANONYMOUS_POSTS, true)
        val thread = ask(anonymous = true)
        val own = List(2) { answer(thread, author, anonymous = true) }
        answer(thread, other)

        for (reader in listOf(other, tutor)) {
            val shown = reader.run(thread(thread))
            val pseudonym = shown.id("thread.creatorId")
            assertThat(pseudonym).isNotEqualTo(author.id)
            assertThat(shown.ids("thread.posts[*].authorId")).containsExactly(pseudonym, pseudonym, other.id)
            assertThat(shown.id("thread.question.authorId")).isEqualTo(pseudonym)
            assertThat(shown.text("thread.anonymous")).isEqualTo("true")
            assertThat(reader.run("""{ otherUserForumActivityByUserId(otherUserId: "${author.id}") { creationTime } }""")
                .texts("otherUserForumActivityByUserId[*].creationTime")).isEmpty()
            assertThat(reader.run("""{ forumActivity(id: "$course") { thread { title creatorId } post { authorId } } }""")
                .texts("forumActivity[?(@.thread.title == 'Why?')].thread.creatorId")).isNotEmpty.doesNotContain(author.id.toString())
        }
        val forAuthor = author.run(thread(thread))
        assertThat(forAuthor.id("thread.creatorId")).isEqualTo(author.id)
        assertThat(forAuthor.ids("thread.posts[*].id")).containsAll(own)
        assertThat(author.run("{ forumActivityByUserId { courseId } }").ids("forumActivityByUserId[*].courseId")).hasSize(3)
        author.run("""mutation { selectAnswer(postId: "${own[0]}") { id } }""").id("selectAnswer.id")
        assertThat(events.of<ForumActivityEvent>().filter { it.userId == author.id }).isEmpty()
        // another thread gives no hint that it is the same person
        assertThat(other.run(thread(ask(anonymous = true))).id("thread.creatorId")).isNotEqualTo(other.run(thread(thread)).id("thread.creatorId"))
    }

    @Test
    fun `threads point to contents of their course`() {
        val content = contentIn(course)
        val thread = ask(content = content)
        val byContent = """{ threadsByContentId(id: "$content") { id threadContentReference { pageNumber } } }"""
        assertThat(other.run(byContent).text("threadsByContentId[0].threadContentReference.pageNumber")).isEqualTo("3")
        assertThat(outsider.errorOf(byContent)).isEqualTo("NO_ACCESS")

        fun move(target: UUID) = """mutation { addThreadToContent(threadContentReference: {threadId: "$thread", contentId: "$target", timeStampSeconds: 9}) { contentId } }"""
        val next = contentIn(course)
        assertThat(author.run(move(next)).id("addThreadToContent.contentId")).isEqualTo(next)
        assertThat(other.errorOf(move(content))).isEqualTo("ForumPermissionException")
        assertThat(author.errorOf(move(contentIn(UUID.randomUUID())))).isEqualTo("InvalidInputException")
        publisher.publish(ContentChangeEvent(listOf(next), CrudOperation.DELETE))
        eventually { author.run(thread(thread)).path("thread.threadContentReference").valueIsNull() }
    }

    @Test
    fun `latest activity and open questions`() {
        val threads = List(5) { ask(title = "Question $it") }
        val answered = answer(threads[0])
        author.run("""mutation { selectAnswer(postId: "$answered") { id } }""").id("selectAnswer.id")
        val activity = other.run("""{ forumActivity(id: "$course") { thread { title } post { id } courseId } }""")
        assertThat(activity.texts("forumActivity[*].thread.title")).containsExactly("Question 0", "Question 4", "Question 3", "Question 2")
        assertThat(activity.id("forumActivity[0].post.id")).isEqualTo(answered)
        activity.path("forumActivity[1].post").valueIsNull()

        other.run("""mutation { upvotePost(postId: "${questionPost(threads[3])}") { id } }""").id("upvotePost.id")
        jdbc.update("update media.forum_thread set created_at = created_at - interval '1 year' where id = ?", threads[1])
        ask(title = "Question 5")
        val open = other.run("""{ openQuestionByCourseId(id: "$course") { title } }""").texts("openQuestionByCourseId[*].title")
        assertThat(open).hasSize(4).startsWith("Question 3").doesNotContain("Question 0", "Question 1")
    }

    @Test
    fun `can be switched off`() {
        val thread = ask()
        change(MediaSettings.FORUM_ENABLED, false)
        assertThat(author.errorOf(thread(thread))).isEqualTo("FEATURE_DISABLED")
        assertThat(author.errorOf(postMutation(thread))).isEqualTo("FEATURE_DISABLED")
        assertThat(author.run("{ forumActivityByUserId { creationTime } }").texts("forumActivityByUserId")).isEmpty()
        assertThat(author.run("""{ openQuestionByCourseId(id: "$course") { id } }""").texts("openQuestionByCourseId")).isEmpty()
    }

    @Test
    fun `goes with the course`() {
        val thread = ask()
        author.run("""mutation { selectAnswer(postId: "${answer(thread)}") { id } }""").id("selectAnswer.id")
        repeat(2) { publisher.publish(CourseChangeEvent(course, CrudOperation.DELETE)) }
        eventually { assertThat(count("forum") + count("forum_post")).isZero() }
        allEventsHandled()
    }
}
