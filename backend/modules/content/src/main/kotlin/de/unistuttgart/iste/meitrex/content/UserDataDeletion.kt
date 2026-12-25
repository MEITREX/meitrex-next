package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import java.sql.Types

/** Deletes what a user has learned. Contents do not say who wrote them. */
@Component
class UserDataDeletion(private val jdbc: JdbcClient, private val courses: CourseApi) {
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val joinedAgain = event.courseId != null && courses.membershipsOfUser(event.userId).any { it.courseId == event.courseId }
        if (joinedAgain) return
        val contents = if (event.courseId == null) "" else "and content_id in (select id from content.content where course_id = :courseId)"
        val stages = if (event.courseId == null) "" else
            "and stage_id in (select st.id from content.stage st join content.section se on se.id = st.section_id where se.course_id = :courseId)"
        event.run("delete from content.progress where user_id = :userId $contents")
        event.run("delete from content.progress_log where user_id = :userId $contents")
        event.run("delete from content.completed_stage where user_id = :userId $stages")
    }

    private fun UserDataDeletionEvent.run(sql: String) =
        jdbc.sql(sql).param("userId", userId).param("courseId", courseId, Types.OTHER).update()
}
