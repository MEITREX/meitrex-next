package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import java.sql.Types

/** Deletes the answers of a user, also from the statistics about questions. */
@Component
class UserDataDeletion(private val jdbc: JdbcClient, private val courses: CourseApi) {
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val joinedAgain = event.courseId != null && courses.membershipsOfUser(event.userId).any { it.courseId == event.courseId }
        if (joinedAgain) return
        val quizzes = "(select assessment_id from quiz.quiz where course_id = :courseId)"
        val inQuiz = if (event.courseId == null) "" else "and quiz_id in $quizzes"
        val ofQuestion = if (event.courseId == null) "" else "and question_id in (select item_id from quiz.question where quiz_id in $quizzes)"
        event.run("delete from quiz.question_result where user_id = :userId $ofQuestion")
        event.run("delete from quiz.question_selection where user_id = :userId $inQuiz")
        event.run("delete from quiz.rounds_of_day where user_id = :userId $inQuiz")
    }

    private fun UserDataDeletionEvent.run(sql: String) =
        jdbc.sql(sql).param("userId", userId).param("courseId", courseId, Types.OTHER).update()
}
