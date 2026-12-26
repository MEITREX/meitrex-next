package de.unistuttgart.iste.meitrex.media

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivity
import de.unistuttgart.iste.meitrex.contracts.event.ForumActivityEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordDeletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserRenamedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.upload.Uploads
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.membership
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

class UserDataTest(@Autowired val publisher: DomainEvents, @Autowired val uploads: Uploads) : MediaTest() {
    /** A course with one content and one exercise. */
    private inner class Course {
        val id: UUID = UUID.randomUUID()
        val content = contentIn(id)
        val exercise: UUID = UUID.randomUUID()
        val task: UUID = UUID.randomUUID()
        val administrator = userInCourse(id, UserRoleInCourse.ADMINISTRATOR)

        init {
            jdbc.update("insert into media.submission_exercise values (?, ?, now() + interval '1 day')", exercise, id)
            jdbc.update("insert into media.submission_task values (?, ?, 'Task', 1, 10)", task, exercise)
            every { contents.contentsByCourseId(id) } returns listOf(mockk<Content> { every { id } returns content })
        }
    }

    private lateinit var first: Course
    private lateinit var second: Course
    private lateinit var ada: LoggedInUser
    private lateinit var bob: LoggedInUser
    private val memberships = mutableMapOf<UUID, List<UUID>>()

    @BeforeEach
    fun prepare() {
        first = Course()
        second = Course()
        ada = member("ada")
        bob = member("bob")
        change(MediaSettings.ANONYMOUS_POSTS, true)
        every { courses.membershipsInCourse(any()) } answers {
            listOf(ada, bob).map { user -> mockk<CourseMembership> { every { userId } returns user.id; every { role } returns UserRoleInCourse.ADMINISTRATOR } }
        }
        every { courses.membershipsOfUser(any(), any()) } answers {
            memberships[firstArg()].orEmpty().map { course -> mockk<CourseMembership> { every { courseId } returns course } }
        }
    }

    private fun member(name: String) = testUser(
        UUID.randomUUID(), membership(first.id, UserRoleInCourse.ADMINISTRATOR), membership(second.id, UserRoleInCourse.ADMINISTRATOR),
    ).copy(userName = "$name.login", firstName = "$name-first", lastName = "$name-last", nickname = "$name-nick")

    // --- what people do ---

    private fun LoggedInUser.record(name: String, vararg contentIds: UUID, file: Boolean = true): UUID {
        val id = run(
            "mutation(\$input: CreateMediaRecordInput!) { createMediaRecord(input: \$input) { id } }",
            "input" to mapOf("name" to name, "type" to "DOCUMENT", "contentIds" to contentIds.map { it.toString() }),
        ).id("createMediaRecord.id")
        if (file) {
            storage.upload(uploadUrl(id))
            run("""mutation { confirmMediaRecordUpload(id: "$id") { id } }""").id("confirmMediaRecordUpload.id")
        }
        return id
    }

    private fun LoggedInUser.read(record: UUID) =
        run("""mutation { logMediaRecordWorkedOn(mediaRecordId: "$record") { id } }""").id("logMediaRecordWorkedOn.id")

    private fun LoggedInUser.addRecord(course: Course, record: UUID) =
        run("""mutation { setMediaRecordsForCourse(courseId: "${course.id}", mediaRecordIds: ["$record"]) { id } }""").id("setMediaRecordsForCourse[0].id")

    private fun LoggedInUser.ask(course: Course, anonymous: Boolean = false): UUID {
        val forum = run("""{ forumByCourseId(id: "${course.id}") { id } }""").id("forumByCourseId.id")
        return run("""mutation { createQuestionThread(thread: {forumId: "$forum", title: "Why?", question: {content: "<p>Why?</p>", anonymous: $anonymous}}) { id } }""")
            .id("createQuestionThread.id")
    }

    private fun LoggedInUser.answer(thread: UUID, text: String = "<p>Because.</p>", anonymous: Boolean = false): UUID = run(
        "mutation(\$post: InputPost!) { addPost(post: \$post) { id } }",
        "post" to mapOf("threadId" to thread.toString(), "content" to text, "anonymous" to anonymous),
    ).id("addPost.id")

    private fun LoggedInUser.vote(post: UUID) = run("""mutation { upvotePost(postId: "$post") { id } }""").id("upvotePost.id")

    private fun LoggedInUser.select(post: UUID) = run("""mutation { selectAnswer(postId: "$post") { selectedAnswer { id } } }""")

    private fun thread(id: UUID) =
        """{ thread(id: "$id") { creatorId anonymous posts { id authorId content upvotedByUsers } ... on QuestionThread { selectedAnswer { id authorId } } } }"""

    /** Returns the ids of the solution and of its two files, one of which was never uploaded. */
    private fun LoggedInUser.handIn(course: Course): List<UUID> {
        val solution = run("""mutation { uploadSolution(solution: {courseId: "${course.id}", submissionExerciseId: "${course.exercise}"}) { id } }""")
            .id("uploadSolution.id")
        val files = listOf("$firstName.pdf", "never.pdf").map { name ->
            run("""mutation { createSolutionFile(name: "$name", solutionId: "$solution", assessmentId: "${course.exercise}", fileSize: 10) { id uploadUrl } }""")
        }
        storage.upload(files[0].text("createSolutionFile.uploadUrl"))
        run("""mutation { confirmSubmissionFileUpload(fileId: "${files[0].id("createSolutionFile.id")}") { id } }""").id("confirmSubmissionFileUpload.id")
        course.administrator.run("""mutation { updateResult(result: {id: "$solution", assessmentId: "${course.exercise}", courseId: "${course.id}",
            status: passed, results: [{itemId: "${course.task}", score: 7}]}) { status } }""").text("updateResult.status")
        return listOf(solution) + files.map { it.id("createSolutionFile.id") }
    }

    private fun LoggedInUser.provide(course: Course): UUID =
        run("""mutation { createExerciseFile(name: "sheet.pdf", assessmentId: "${course.exercise}", fileSize: 10) { id uploadUrl } }""").let { created ->
            storage.upload(created.text("createExerciseFile.uploadUrl"))
            val id = created.id("createExerciseFile.id")
            run("""mutation { confirmSubmissionFileUpload(fileId: "$id") { id } }""").id("confirmSubmissionFileUpload.id")
        }

    /** Each hears of an answer of the other. */
    private fun answerEachOther(course: Course) {
        bob.answer(ada.ask(course))
        ada.answer(bob.ask(course))
    }

    /** Something in every table, in one course. Returns the media record. */
    private fun LoggedInUser.work(course: Course): UUID {
        val record = record("Slides", course.content)
        read(record)
        val thread = ask(course)
        vote(answer(thread))
        answer(ask(course, anonymous = true), anonymous = true)
        handIn(course)
        provide(course)
        return record
    }

    // --- what is left ---

    private val tables = listOf(
        "media_record", "media_record_course", "media_record_content", "media_record_progress", "finished_content", "pending_upload", "disposal",
        "embedded_files", "material_notice",
        "forum", "forum_thread", "forum_post", "forum_vote", "forum_notice", "submission_exercise", "submission_task", "submission_solution",
        "submission_score", "submission_file",
    )

    /** Rows that contain the text in any column, by table. */
    private fun rowsWith(text: String): Map<String, List<String>> = tables.associateWith { table ->
        jdbc.queryForList("select t::text from media.$table t where t::text ilike ? order by 1", String::class.java, "%$text%").filterNotNull()
    }.filterValues { it.isNotEmpty() }

    private fun delete(user: LoggedInUser, course: Course? = null) {
        publisher.publish(UserDataDeletionEvent(user.id, course?.id))
        allEventsHandled()
    }

    @Test
    fun `the test knows all tables`() {
        assertThat(jdbc.queryForList("select tablename from pg_tables where schemaname = 'media'", String::class.java) - "flyway_schema_history")
            .containsExactlyInAnyOrderElementsOf(tables)
    }

    @Test
    fun `nothing of a deleted user is left, and nobody else loses anything`() {
        val records = listOf(ada, bob).flatMap { user ->
            user.record("Unused")
            listOf(user.work(first), user.work(second))
        }
        records.forEach { ada.read(it) }
        records.forEach { bob.read(it) }
        answerEachOther(first)
        val ofBob = rowsWith(bob.id.toString())
        assertThat(ofBob.keys).containsExactlyInAnyOrder(
            "media_record", "media_record_progress", "finished_content", "forum_post", "forum_vote", "forum_notice", "submission_solution",
            "submission_file", "pending_upload",
        )
        assertThat(rowsWith(ada.id.toString()).keys).isEqualTo(ofBob.keys)
        val storedBefore = stored().size
        assertThat(stored().keys.filter { ada.id.toString() in it || ada.firstName in it }).isEmpty()

        repeat(2) { delete(ada) }

        assertThat(rowsWith(ada.id.toString())).isEmpty()
        for (name in listOf(ada.userName, ada.firstName, ada.lastName)) assertThat(rowsWith(name)).isEmpty()
        assertThat(rowsWith(bob.id.toString())).isEqualTo(ofBob)
        assertThat(stored()).hasSize(storedBefore - 3) // the unused record and what she handed in twice
        assertThat(count("media_record")).isEqualTo(5)
        assertThat(count("submission_solution") to count("submission_score")).isEqualTo(2 to 2)
        assertThat(count("submission_file")).isEqualTo(4 + 4) // of Bob's solutions, and those of the exercises
        assertThat(count("forum_post")).isEqualTo(20)
    }

    @Test
    fun `whoever leaves a course is only forgotten there`() {
        ada.work(first)
        val shared = ada.record("In both courses", first.content, second.content)
        ada.addRecord(second, shared)
        val ofFirst = ada.record("Only in the first", first.content)
        listOf(shared, ofFirst).forEach { ada.read(it) }
        bob.work(first)
        listOf(first, second).forEach(::answerEachOther)
        val ofBob = rowsWith(bob.id.toString())
        val before = rowsWith(ada.id.toString())
        ada.work(second)
        memberships[ada.id] = listOf(second.id)

        repeat(2) { delete(ada, first) }

        val left = rowsWith(ada.id.toString())
        assertThat(left["media_record"]).hasSize(4).containsAll(before["media_record"]) // they belong to her
        assertThat(jdbc.queryForList("select media_record_id from media.media_record_progress where user_id = ?", UUID::class.java, ada.id))
            .hasSize(2).contains(shared).doesNotContain(ofFirst) // the other one is of the second course
        assertThat(jdbc.queryForList("select content_id from media.finished_content where user_id = ?", UUID::class.java, ada.id)).doesNotContain(first.content)
        assertThat(left["forum_post"]).hasSize(6)
        assertThat(left["forum_notice"]).hasSize(1)
        assertThat(left["forum_vote"]).hasSize(1)
        assertThat(left["submission_solution"]).hasSize(1).allMatch { second.exercise.toString() in it }
        assertThat(left["submission_file"]).hasSize(3)
        assertThat(rowsWith(bob.id.toString())).isEqualTo(ofBob)

        memberships.remove(ada.id)
        delete(ada, second)
        assertThat(rowsWith(ada.id.toString()).keys).containsExactly("media_record")
    }

    @Test
    fun `whoever has joined again finds everything`() {
        ada.work(first)
        val before = rowsWith(ada.id.toString())
        memberships[ada.id] = listOf(first.id)
        delete(ada, first)
        assertThat(rowsWith(ada.id.toString())).isEqualTo(before)
    }

    @Test
    fun `records in use stay with the administrators of the course, the others go`() {
        val used = ada.record("Used", first.content)
        val inCourse = ada.record("Only in the course").also { ada.addRecord(first, it) }
        val unused = ada.record("Unused")
        val waiting = ada.record("Without a file", file = false)
        ada.uploadUrl(used).let { storage.upload(it, etag = "v2", size = 1L shl 50) } // will be rejected after she is gone
        delete(ada)

        assertThat(events.of<MediaRecordDeletedEvent>().map { it.mediaRecordId }).containsExactlyInAnyOrder(unused, waiting)
        assertThat(stored().keys.filter { "/uploads/" !in it }).hasSize(2)
        for (record in listOf(used, inCourse)) {
            val shown = first.administrator.run("""{ mediaRecordsByIds(ids: ["$record"]) { creatorId downloadUrl } }""")
            assertThat(shown.id("mediaRecordsByIds[0].creatorId")).isEqualTo(DELETED_USER)
            assertThat(shown.text("mediaRecordsByIds[0].downloadUrl")).isNotEmpty()
        }
        events.all.clear()
        jdbc.update("update media.pending_upload set next_check_at = now()")
        uploads.checkPending()
        assertThat(events.of<NotificationEvent>()).isEmpty()
        first.administrator.run("""mutation { updateMediaRecord(input: {id: "$used", name: "New", type: DOCUMENT, contentIds: []}) { name } }""")
            .text("updateMediaRecord.name").let { assertThat(it).isEqualTo("New") }

        // without a course nobody could manage them
        publisher.publish(CourseChangeEvent(first.id, CrudOperation.DELETE))
        allEventsHandled()
        assertThat(count("media_record")).isZero()
        jdbc.update("delete from media.pending_upload")
        assertThat(stored().keys.filter { "/uploads/" !in it }).isEmpty()
    }

    @Test
    fun `discussions go on without the author`() {
        val open = ada.ask(first)
        val ofBob = bob.answer(open)
        val question = bob.ask(first)
        val ofAda = ada.answer(question)
        val hidden = bob.ask(first)
        repeat(2) { ada.answer(hidden, anonymous = true) }
        bob.vote(ofAda)
        ada.vote(ofBob)
        delete(ada)
        events.all.clear()

        val shown = bob.run(thread(question))
        assertThat(shown.ids("thread.posts[*].authorId")).containsExactly(DELETED_USER)
        assertThat(shown.ids("thread.posts[0].upvotedByUsers")).containsExactly(bob.id)
        assertThat(bob.run(thread(open)).ids("thread.posts[0].upvotedByUsers")).isEmpty()
        assertThat(bob.run(thread(hidden)).ids("thread.posts[*].authorId")).containsExactly(DELETED_USER, DELETED_USER)

        // she earns nothing any more, those who helped her still do
        assertThat(bob.select(ofAda).id("selectAnswer.selectedAnswer.id")).isEqualTo(ofAda)
        assertThat(events.of<ForumActivityEvent>()).isEmpty()
        assertThat(first.administrator.select(ofBob).id("selectAnswer.selectedAnswer.id")).isEqualTo(ofBob)
        assertThat(events.of<ForumActivityEvent>().map { it.userId to it.activity }).containsExactly(bob.id to ForumActivity.ANSWER_ACCEPTED)
    }

    @Test
    fun `an accepted answer stays accepted`() {
        val question = bob.ask(first)
        val answer = ada.answer(question)
        bob.select(answer).id("selectAnswer.selectedAnswer.id")
        delete(ada)
        assertThat(bob.run(thread(question)).id("thread.selectedAnswer.id")).isEqualTo(answer)
        assertThat(bob.run(thread(question)).id("thread.selectedAnswer.authorId")).isEqualTo(DELETED_USER)
    }

    @Test
    fun `mentions lose the name`() {
        fun mention(user: LoggedInUser) =
            """<span data-type="mention" class="mention" data-id="${user.id}" data-label="${user.nickname}">@${user.nickname}</span>"""
        val text = "<p>Ask ${mention(ada)} or ${mention(bob)}, <a href=\"https://example.org/users/${ada.id}\">here</a> &amp; there.</p>"
        val posts = listOf(first, second).map { course -> course to bob.answer(bob.ask(course), text) }
        fun content(post: UUID) = jdbc.queryForObject("select content from media.forum_post where id = ?", String::class.java, post)!!
        val before = content(posts[1].second)

        delete(ada, first)
        assertThat(content(posts[0].second)).contains("@deleted", mention(bob), "users/$DELETED_USER", "&amp; there.").doesNotContain("ada-nick", ada.id.toString())
        assertThat(content(posts[1].second)).isEqualTo(before)
        delete(ada)
        assertThat(content(posts[1].second)).isEqualTo(content(posts[0].second))
    }

    @Test
    fun `mentions follow the nickname`() {
        fun mention(user: LoggedInUser, name: String) = """<span data-type="mention" class="mention" data-id="${user.id}" data-label="$name">@$name</span>"""
        val post = bob.answer(bob.ask(first), "<p>${mention(ada, ada.userName)} and ${mention(bob, "bob")}</p>")
        fun content() = jdbc.queryForObject("select content from media.forum_post where id = ?", String::class.java, post)!!
        assertThat(content()).contains(ada.userName)
        publisher.publish(UserRenamedEvent(ada.id, "T-Rex <3"))
        allEventsHandled()
        assertThat(content()).contains("@T-Rex &lt;3</span>", mention(bob, "bob")).doesNotContain(ada.userName)
    }

    @Test
    fun `nobody is the deleted user`() {
        val nobody = userInCourse(first.id, id = DELETED_USER)
        val thread = ada.ask(first)
        val post = ada.answer(thread)
        val record = ada.record("Used", first.content)
        delete(ada)
        assertThat(nobody.errorOf("""mutation { updatePost(post: {id: "$post", content: "<p>x</p>"}) { id } }""")).isEqualTo("ForumPermissionException")
        assertThat(nobody.errorOf("""mutation { deletePost(postId: "$post") { id } }""")).isEqualTo("ForumPermissionException")
        assertThat(nobody.errorOf("""mutation { deleteThread(threadId: "$thread") { id } }""")).isEqualTo("ForumPermissionException")
        assertThat(nobody.errorOf("""mutation { deleteMediaRecord(id: "$record") }""")).isEqualTo("NoAccessToMediaRecordException")
        assertThat(nobody.run("{ userMediaRecords { id } }").texts("userMediaRecords")).isEmpty()
        assertThat(bob.run("""{ otherUserForumActivityByUserId(otherUserId: "$DELETED_USER") { creationTime } }""")
            .texts("otherUserForumActivityByUserId")).isEmpty()
        locked += first.content
        assertThat(nobody.run("""{ mediaRecordsByIds(ids: ["$record"]) { downloadUrl } }""").text("mediaRecordsByIds[0].downloadUrl")).isEmpty()
        val withoutCourses = testUser(DELETED_USER)
        assertThat(withoutCourses.errorOf("""{ mediaRecordsByIds(ids: ["$record"]) { id } }""")).isEqualTo("NoAccessToMediaRecordException")
    }
}
