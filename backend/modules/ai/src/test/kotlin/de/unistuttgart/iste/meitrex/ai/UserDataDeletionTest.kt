package de.unistuttgart.iste.meitrex.ai

import de.unistuttgart.iste.meitrex.ai.fake.FakeOpenAiServer.Reply
import de.unistuttgart.iste.meitrex.ai.ingestion.JobKind
import de.unistuttgart.iste.meitrex.ai.llm.Usage
import de.unistuttgart.iste.meitrex.ai.tutor.ChatStore
import de.unistuttgart.iste.meitrex.ai.tutor.LiveTurns
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.AskedTutorAQuestionEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.util.AopTestUtils
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.TimeUnit

class UserDataDeletionTest(
    @Autowired val deletion: UserDataDeletion, @Autowired val chats: ChatStore, @Autowired val live: LiveTurns, @Autowired val usage: Usage,
    @Autowired val events: DomainEvents, @Autowired val transaction: TransactionTemplate,
) : AiTest() {
    private val other = userInCourse(course)

    /** What the listener does, but in this thread: the bean itself would do it in the background. */
    private fun delete(userId: UUID, courseId: UUID?) =
        transaction.executeWithoutResult { AopTestUtils.getUltimateTargetObject<UserDataDeletion>(deletion).on(UserDataDeletionEvent(userId, courseId)) }

    /** Every row of the module, as text, in which the user id occurs, with its table. */
    private fun rowsWith(userId: UUID): Map<String, Int> =
        jdbc.sql("select table_name from information_schema.tables where table_schema = 'ai' and table_type = 'BASE TABLE'").query(String::class.java).list().filterNotNull()
            .associateWith { table -> jdbc.sql("select count(*) from ai.\"$table\" t where to_jsonb(t)::text like :id").param("id", "%$userId%").query(Int::class.java).single() }
            .filterValues { it > 0 }

    private fun count(table: String, condition: String = "true") = jdbc.sql("select count(*) from ai.$table where $condition").query(Int::class.java).single()

    /** One of everything in each of the two courses, and a chat and a use without a course. */
    private fun fill(user: LoggedInUser) {
        for (place in listOf(course, otherCourse, null)) {
            for (chat in listOf(chats.createChat(user.id, place, "Title"), chats.legacyChat(user.id, place))) {
                chats.startTurn(chat, "Question")
                jdbc.sql("insert into ai.chat_source (chat_id, number, source_id, position, title) values (:chat, 1, :source, 1, 'Page')")
                    .param("chat", chat.id).param("source", UUID.randomUUID()).update()
            }
            jdbc.sql("insert into ai.usage (user_id, course_id, task, role, model, prompt_tokens, duration_ms, outcome) values (:user, :course, 'tutor', 'CHAT', 'chat', 7, 1, 'OK')")
                .param("user", user.id).param("course", place).update()
        }
        for (content in listOf(open, foreign)) {
            jdbc.sql(
                """insert into ai.proactive_feedback (id, user_id, assessment_id, feedback_text, correctness, success) values (gen_random_uuid(), :user, :content, 'Good', 1, true)""",
            ).param("user", user.id).param("content", content.id).update()
            jdbc.sql("insert into ai.student_code (student_id, assignment_id, course_id, commit_sha, files, submitted_at) values (:user, :content, :course, 'abc', '{}', now())")
                .param("user", user.id).param("content", content.id).param("course", content.metadata.courseId).update()
            for (state in listOf("QUEUED", "FAILED", "DONE")) {
                val job = UUID.randomUUID()
                queue.enqueue(JobKind.PROACTIVE_FEEDBACK, job, mapOf("userId" to user.id, "assessmentId" to content.id))
                jdbc.sql("update ai.job set state = :state where subject_id = :id").param("state", state).param("id", job).update()
            }
        }
        jdbc.sql("insert into ai.activity (id, user_id, kind, reserved_tokens) values (gen_random_uuid(), :user, 'TURN', 0)").param("user", user.id).update()
    }

    private val everything = mapOf("chat" to 6, "chat_turn" to 6, "usage" to 3, "proactive_feedback" to 2, "student_code" to 2, "job" to 6, "activity" to 1)

    @Test
    fun `nothing is left of a deleted user, and others keep everything`() {
        listOf(student, other).forEach(::fill)
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        assertThat(rowsWith(student.id)).isEqualTo(everything)

        events.publish(UserDataDeletionEvent(student.id, null))
        await().untilAsserted { assertThat(rowsWith(student.id)).isEmpty() }
        delete(student.id, null) // the repetition

        assertThat(rowsWith(other.id)).isEqualTo(everything)
        assertThat(count("chat_source")).isEqualTo(6)
        assertThat(count("usage", "user_id is null and prompt_tokens = 7")).isEqualTo(3)
        assertThat(jobState(openRecord.id)).isEqualTo("QUEUED")
    }

    @Test
    fun `after leaving a course only the data of that course goes`() {
        listOf(student, other).forEach(::fill)

        repeat(2) { delete(student.id, course) }

        assertThat(rowsWith(student.id)).isEqualTo(mapOf("chat" to 4, "chat_turn" to 4, "usage" to 2, "proactive_feedback" to 1, "student_code" to 1, "job" to 3, "activity" to 2))
        assertThat(count("chat", "user_id = '${student.id}' and course_id = '$course'")).isZero()
        assertThat(count("proactive_feedback", "user_id = '${student.id}' and assessment_id = '${foreign.id}'")).isEqualTo(1)
        assertThat(count("job", "payload ->> 'userId' = '${student.id}' and payload ->> 'assessmentId' = '${foreign.id}'")).isEqualTo(3)
        assertThat(count("usage", "user_id is null and course_id = '$course'")).isEqualTo(1)
        assertThat(rowsWith(other.id)).isEqualTo(everything)
    }

    @Test
    fun `leaving a course does not reset the limit of tokens, and after a day nobody is named`() {
        fill(student)
        jdbc.sql("insert into ai.usage (at, user_id, course_id, task, role, model, prompt_tokens, duration_ms, outcome) values (now() - interval '25 hours', :user, :course, 'x', 'CHAT', 'm', 100, 1, 'OK')")
            .param("user", student.id).param("course", course).update()
        repeat(2) { delete(student.id, course) }
        assertThat(usage.tokensOfUser(student.id)).isEqualTo(21)
        assertThat(usage.tokensInLastDay(course)).isEqualTo(7)
        assertThat(jdbc.sql("select to_jsonb(a)::text from ai.activity a").query(String::class.java).list()).hasSize(2).allMatch { "$course" !in it!! }

        jdbc.sql("update ai.activity set at = at - interval '1 day'").update()
        jdbc.sql("update ai.usage set at = at - interval '1 day'").update()
        usage.forgetUsers()
        assertThat(rowsWith(student.id)).doesNotContainKeys("usage", "activity")

        delete(student.id, null)
        fill(student)
        delete(student.id, course)
        delete(student.id, null)
        assertThat(rowsWith(student.id)).isEmpty()
    }

    @Test
    fun `chats, feedback and the use of AI are kept for as long as the settings say`() {
        fill(student)
        val left = { listOf("chat", "proactive_feedback", "usage").map { count(it, "true") } }
        val filled = left()
        jdbc.sql("update ai.chat set updated_at = now() - interval '20 days'").update()
        jdbc.sql("update ai.proactive_feedback set created_at = now() - interval '20 days'").update()
        jdbc.sql("update ai.usage set at = now() - interval '20 days'").update()
        val keep = { days: Int -> listOf(AiSettings.RETENTION_DAYS, AiSettings.USAGE_RETENTION_DAYS).forEach { settings.set(it.key, days, null) } }
        try {
            keep(21)
            maintenance.deleteExpired()
            assertThat(left()).isEqualTo(filled)
            keep(19)
            settings.set(AiSettings.RETENTION_DAYS.key, 0, null)
            maintenance.deleteExpired()
            assertThat(left()).describedAs("0 keeps the chats and the feedback").isEqualTo(filled.dropLast(1) + 0)
            keep(19)
            maintenance.deleteExpired()
            assertThat(left()).containsOnly(0)
        } finally {
            listOf(AiSettings.RETENTION_DAYS, AiSettings.USAGE_RETENTION_DAYS).forEach { settings.reset(it.key, null) }
        }
    }

    @Test
    fun `who is a member again keeps the data`() {
        fill(student)
        val membership = course.let { id -> mockk<CourseMembership> { every { courseId } returns id } }
        every { courses.membershipsOfUser(student.id, any()) } returns listOf(membership)

        delete(student.id, course)

        assertThat(rowsWith(student.id)).isEqualTo(everything)
    }

    @Test
    fun `an answer that is being written is neither stored nor announced`() {
        openAi.script += Reply.Hanging("A tree is")
        val turnId = api.asUser(student).document("mutation { startTutorTurn(input: { question: \"What is a tree?\", courseId: \"$course\" }) { id } }")
            .execute().path("startTutorTurn.id").entity(UUID::class.java).get()
        val running = live[turnId]!!
        await().until { openAi.chatRequests().isNotEmpty() }

        delete(student.id, null)

        assertThat(running.finished.get(5, TimeUnit.SECONDS).answer).isNull()
        assertThat(rowsWith(student.id) - "usage").isEmpty()
        assertThat(published.of<AskedTutorAQuestionEvent>()).isEmpty()
        // the use is recorded when the request ends; the event sent a day later takes the user out of it
        await().until { count("usage") > 0 }
        delete(student.id, null)
        assertThat(rowsWith(student.id)).isEmpty()
    }

    @Test
    fun `feedback that is being written is not stored`() {
        val job = UUID.randomUUID()
        queue.enqueue(JobKind.PROACTIVE_FEEDBACK, job, mapOf("userId" to student.id, "assessmentId" to open.id, "correctness" to 0.5, "contentType" to "QUIZ"))
        openAi.respond = {
            delete(student.id, null)
            Reply.Text("Well done!")
        }
        worker.runDue()

        assertThat(openAi.chatRequests()).hasSize(1)
        assertThat(count("proactive_feedback")).isZero()
        assertThat(count("job")).isZero()
    }
}
