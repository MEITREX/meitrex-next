package de.unistuttgart.iste.meitrex.ai.llm

import de.unistuttgart.iste.meitrex.ai.uuid
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.UUID

/** What one call consumed. Until the gateway reports it, it is estimated from the number of characters. */
class Consumption(private val sentCharacters: Int?) {
    @Volatile var promptTokens: Int? = null
    @Volatile var completionTokens: Int? = null
    @Volatile var receivedCharacters = 0

    /** The request was turned down before a model worked on it. */
    @Volatile var isFree = false

    val isEstimated get() = !isFree && sentCharacters != null && promptTokens == null
    val prompt get() = if (isFree) 0 else promptTokens ?: sentCharacters?.let(::estimate)
    val completion get() = if (isFree) 0 else completionTokens ?: sentCharacters?.let { estimate(receivedCharacters) }

    private fun estimate(characters: Int) = (characters + 3) / 4
}

/** One row per call of a model, without any text. */
@Component
class Usage(private val jdbc: JdbcClient) {
    fun record(context: CallContext, role: ModelRole, model: String, consumption: Consumption, millis: Long, outcome: String) {
        jdbc.sql(
            """insert into ai.usage (user_id, course_id, task, role, model, prompt_tokens, completion_tokens, estimated, duration_ms, outcome)
               values (:user, :course, :task, :role, :model, :prompt, :completion, :estimated, :millis, :outcome)""",
        ).param("user", context.userId).param("course", context.courseId).param("task", context.task).param("role", role.name)
            .param("model", model).param("prompt", consumption.prompt).param("completion", consumption.completion).param("estimated", consumption.isEstimated)
            .param("millis", millis.toInt()).param("outcome", outcome).update()
    }

    fun tokensOfUser(userId: UUID): Long = jdbc.sql(
        """select (select coalesce(sum(coalesce(prompt_tokens, 0) + coalesce(completion_tokens, 0)), 0) from ai.usage where user_id = :user and at > now() - interval '1 day')
                + (select coalesce(sum(reserved_tokens), 0) from ai.activity where user_id = :user and kind = '$LEFT' and at > now() - interval '1 day')""",
    ).param("user", userId).query(Long::class.java).single()

    /**
     * Takes the user out of the rows of a course they have left. What they used in the last day still counts for them, or
     * leaving and joining again would reset their limit; so the sum is kept for that time, without the course.
     */
    fun forgetInCourse(userId: UUID, courseId: UUID) {
        jdbc.sql(
            """with used as (update ai.usage set user_id = null where user_id = :user and course_id = :course
                             returning at, coalesce(prompt_tokens, 0) + coalesce(completion_tokens, 0) as tokens)
               insert into ai.activity (id, user_id, kind, reserved_tokens, at)
               select gen_random_uuid(), :user, '$LEFT', least(sum(tokens), 2000000000), max(at) from used where at > now() - interval '1 day' having sum(tokens) > 0""",
        ).param("user", userId).param("course", courseId).update()
    }

    /** The limits per user look at one day; after that nobody needs to know who it was. */
    fun forgetUsers() {
        jdbc.sql("delete from ai.activity where at < now() - interval '1 day'").update()
        jdbc.sql("update ai.usage set user_id = null where user_id is not null and at < now() - interval '1 day'").update()
    }

    /** Of everybody in the course, or of the whole installation. */
    fun tokensInLastDay(courseId: UUID?): Long = jdbc.sql(
        """select coalesce(sum(coalesce(prompt_tokens, 0) + coalesce(completion_tokens, 0)), 0) from ai.usage
           where at > now() - interval '1 day' ${if (courseId == null) "" else "and course_id = :course"}""",
    ).apply { courseId?.let { param("course", it) } }.query(Long::class.java).single()

    /** The courses that have used most in 24 hours. */
    fun topCourses(limit: Int): List<Pair<UUID, Long>> = jdbc.sql(
        """select course_id, sum(coalesce(prompt_tokens, 0) + coalesce(completion_tokens, 0)) as tokens from ai.usage
           where at > now() - interval '1 day' and course_id is not null group by course_id having sum(coalesce(prompt_tokens, 0) + coalesce(completion_tokens, 0)) > 0
           order by tokens desc, course_id limit :limit""",
    ).param("limit", limit).query { rs, _ -> rs.uuid("course_id") to rs.getLong("tokens") }.list()

    fun tokensToday(): Map<ModelRole, Long> = jdbc.sql(
        "select role, sum(coalesce(prompt_tokens, 0) + coalesce(completion_tokens, 0)) as tokens from ai.usage where at >= date_trunc('day', now()) group by role",
    ).query { rs, _ -> ModelRole.valueOf(rs.getString("role")) to rs.getLong("tokens") }.list().toMap()

    private companion object {
        /** The kind of activity that stands for the tokens used in a course the user has left. */
        const val LEFT = "LEFT_COURSE"
    }
}
