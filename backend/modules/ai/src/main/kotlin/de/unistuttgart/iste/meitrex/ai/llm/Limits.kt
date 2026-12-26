package de.unistuttgart.iste.meitrex.ai.llm

import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.platform.error.LimitReachedException
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/** What users do that calls models. [reservedTokens] is a rough size: it counts until the real usage is known. */
enum class Activity(val reservedTokens: Int, val perDay: IntSetting? = null) {
    TURN(4000, AiSettings.TURNS_PER_DAY),
    HINT(2000, AiSettings.HINTS_PER_DAY),
    SEARCH(100),
    FEEDBACK(1000),
    TASK(3000),
}

/**
 * The limits per user in 24 hours, besides the [Budget] of all. An activity is counted before its first call, in rows that users cannot delete. An activity
 * that has begun may go over the limit: half an answer helps nobody.
 */
@Service
class Limits(private val jdbc: JdbcClient, private val settings: SettingsService, private val usage: Usage, private val budget: Budget, private val transaction: TransactionTemplate) {
    /**
     * Runs [start] in the transaction that counts the activity, one at a time for each user, so requests sent together cannot
     * all pass. Call [settle] with the id at the end. [courseId] is null for what belongs to no single course.
     */
    fun <T> admit(userId: UUID, activity: Activity, courseId: UUID?, start: (id: UUID) -> T): T {
        budget.requireLeft(courseId)
        return transaction.execute { count(userId, activity, start) }
    }

    private fun <T> count(userId: UUID, activity: Activity, start: (id: UUID) -> T): T {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:user, 13))").param("user", "$userId").query { _, _ -> true }.single()
        activity.perDay?.let { limit -> refuseIf(settings.isReached(limit, count(userId, activity))) }
        refuseIf(settings.isReached(AiSettings.TOKENS_PER_DAY, usage.tokensOfUser(userId) + reserved(userId)))
        val id = UUID.randomUUID()
        jdbc.sql("insert into ai.activity (id, user_id, kind, reserved_tokens) values (:id, :user, :kind, :tokens)")
            .param("id", id).param("user", userId).param("kind", activity.name).param("tokens", activity.reservedTokens).update()
        return start(id)
    }

    /** Null if a limit is reached. */
    fun tryAdmit(userId: UUID, activity: Activity, courseId: UUID?): UUID? = try {
        admit(userId, activity, courseId) { it }
    } catch (_: LimitReachedException) {
        null
    }

    fun settle(id: UUID) {
        jdbc.sql("update ai.activity set reserved_tokens = 0 where id = :id").param("id", id).update()
    }

    private fun refuseIf(isUsedUp: Boolean) {
        if (isUsedUp) throw LimitReachedException("You have used up the AI features for now. Try again in a few hours.", "AI_LIMIT_REACHED")
    }

    private fun count(userId: UUID, activity: Activity): Long =
        jdbc.sql("select count(*) from ai.activity where user_id = :user and kind = :kind and at > now() - interval '1 day'")
            .param("user", userId).param("kind", activity.name).query(Long::class.java).single()

    /** Nothing takes longer than ten minutes; older reservations belong to a process that has died. */
    private fun reserved(userId: UUID): Long =
        jdbc.sql("select coalesce(sum(reserved_tokens), 0) from ai.activity where user_id = :user and at > now() - interval '10 minutes'")
            .param("user", userId).query(Long::class.java).single()
}
