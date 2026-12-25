package de.unistuttgart.iste.meitrex.ai

import de.unistuttgart.iste.meitrex.ai.tutor.LiveTurns
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import java.util.UUID

/** Nothing here is of use to others, so all of it is deleted. Only the numbers in `ai.usage` stay, without the user. */
@Component
class UserDataDeletion(private val jdbc: JdbcClient, private val live: LiveTurns, private val courses: CourseApi, private val contents: ContentApi) {
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val courseId = event.courseId
        if (courseId == null) deleteEverything(event.userId) else deleteInCourse(event.userId, courseId)
    }

    private fun deleteEverything(userId: UUID) {
        deleteChats(userId, null)
        // before the feedback: a job that is storing its result holds its row, so this waits for it
        jdbc.sql("delete from ai.job where payload ->> 'userId' = :user").param("user", "$userId").update()
        jdbc.sql("delete from ai.proactive_feedback where user_id = :user").param("user", userId).update()
        jdbc.sql("delete from ai.student_code where student_id = :user").param("user", userId).update()
        jdbc.sql("delete from ai.activity where user_id = :user").param("user", userId).update()
        jdbc.sql("update ai.usage set user_id = null where user_id = :user").param("user", userId).update()
    }

    /** `ai.activity` does not know the course; its rows live for two days. */
    private fun deleteInCourse(userId: UUID, courseId: UUID) {
        if (courses.membershipsOfUser(userId).any { it.courseId == courseId }) return
        deleteChats(userId, courseId)
        // what belonged to contents deleted earlier went with them
        val contentIds = contents.contentsByCourseId(courseId).map { it.id }.toSqlArray()
        jdbc.sql("delete from ai.job where payload ->> 'userId' = :user and (payload ->> 'assessmentId')::uuid = any(:contents::uuid[])")
            .param("user", "$userId").param("contents", contentIds).update()
        jdbc.sql("delete from ai.proactive_feedback where user_id = :user and assessment_id = any(:contents::uuid[])")
            .param("user", userId).param("contents", contentIds).update()
        jdbc.sql("delete from ai.student_code where student_id = :user and course_id = :course").param("user", userId).param("course", courseId).update()
        jdbc.sql("update ai.usage set user_id = null where user_id = :user and course_id = :course").param("user", userId).param("course", courseId).update()
    }

    /** All chats if [courseId] is null. An answer that is being written finds its row gone and is not stored. */
    private fun deleteChats(userId: UUID, courseId: UUID?) {
        val chats = "from ai.chat where user_id = :user and (:course::uuid is null or course_id = :course::uuid)"
        val running = jdbc.sql("select id from ai.chat_turn where status = 'RUNNING' and chat_id in (select id $chats)")
            .param("user", userId).param("course", courseId).query(UUID::class.java).list().filterNotNull()
        jdbc.sql("delete $chats").param("user", userId).param("course", courseId).update()
        // not earlier, or the end of the turn could be stored and announced first; other processes notice it at their next heartbeat
        running.forEach { live[it]?.cancel?.cancel() }
    }
}
