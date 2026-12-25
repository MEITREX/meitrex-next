package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import java.sql.Types

/** Deletes what a user knows of cards and sets. */
@Component
class UserDataDeletion(private val jdbc: JdbcClient, private val courses: CourseApi) {
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val joinedAgain = event.courseId != null && courses.membershipsOfUser(event.userId).any { it.courseId == event.courseId }
        if (joinedAgain) return
        val sets = "(select assessment_id from flashcard.flashcard_set where course_id = :courseId)"
        val inSet = if (event.courseId == null) "" else "and set_id in $sets"
        val ofCard = if (event.courseId == null) "" else "and flashcard_id in (select item_id from flashcard.flashcard where set_id in $sets)"
        event.run("delete from flashcard.flashcard_progress where user_id = :userId $ofCard")
        event.run("delete from flashcard.flashcard_set_progress where user_id = :userId $inSet")
    }

    private fun UserDataDeletionEvent.run(sql: String) =
        jdbc.sql(sql).param("userId", userId).param("courseId", courseId, Types.OTHER).update()
}
