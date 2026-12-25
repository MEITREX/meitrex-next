package de.unistuttgart.iste.meitrex.assignment

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import java.sql.Types

/**
 * Deletes the grades and UML solutions of a user, with the feedback on them. What the user graded as a tutor belongs to the
 * students and stays, without the name.
 */
@Component
class UserDataDeletion(private val jdbc: JdbcClient, private val courses: CourseApi) {
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val joinedAgain = event.courseId != null && courses.membershipsOfUser(event.userId).any { it.courseId == event.courseId }
        if (joinedAgain) return
        val assignments = if (event.courseId == null) "" else "and assessment_id in (select assessment_id from assignment.assignment where course_id = :courseId)"
        val exercises = if (event.courseId == null) "" else "and exercise_id in (select id from assignment.uml_exercise where course_id = :courseId)"
        event.run("delete from assignment.grading where student_id = :userId $assignments") // the database deletes the single items
        // with solutions and waiting evaluations; a running one finds that its claim is gone and drops its result
        event.run("delete from assignment.uml_submission where student_id = :userId $exercises")
        event.run(
            """update assignment.uml_solution set feedback_tutor_id = '$DELETED_USER' where feedback_tutor_id = :userId
               and submission_id in (select id from assignment.uml_submission where true $exercises)""",
        )
    }

    private fun UserDataDeletionEvent.run(sql: String) =
        jdbc.sql(sql).param("userId", userId).param("courseId", courseId, Types.OTHER).update()
}
