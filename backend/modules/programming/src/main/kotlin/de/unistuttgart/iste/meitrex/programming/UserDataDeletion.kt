package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.programming.git.RepositoryRemoval
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component

@Component
class UserDataDeletion(private val jdbc: JdbcClient, private val courses: CourseApi, private val removal: RepositoryRemoval) {
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val courseId = event.courseId
        if (courseId != null && courses.membershipsOfUser(event.userId).any { it.courseId == courseId }) return
        val concerned = if (courseId == null) "true" else "exercise_id in (select assessment_id from programming.exercise where course_id = :course)"
        val parameters = listOfNotNull("user" to event.userId, courseId?.let { "course" to it }).toMap()

        // waits for builds that are being graded; the order is the same for everybody who takes several of these locks
        jdbc.sql(
            """select assessment_id from programming.exercise
               where assessment_id in (select exercise_id from programming.participation where user_id = :user and $concerned)
               order by assessment_id for no key update""",
        ).params(parameters).query().listOfRows()
        removal.delete("id in (select repository_id from programming.participation where user_id = :user and $concerned)", parameters)
        jdbc.sql("delete from programming.git_token where user_id = :user and $concerned").params(parameters).update()
        // builds of template and solution, and those that staff have started for students
        jdbc.sql(
            """update programming.submission set pushed_by = :nobody
               where pushed_by = :user and repository_id in (select id from programming.repository where $concerned)""",
        ).params(parameters).param("nobody", DELETED_USER).update()
    }
}
