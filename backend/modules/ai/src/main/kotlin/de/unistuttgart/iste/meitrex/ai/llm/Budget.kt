package de.unistuttgart.iste.meitrex.ai.llm

import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.platform.error.LimitReachedException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * What all users together may use in 24 hours, in one course and in the whole installation. The sums go over many rows and are
 * wanted before every activity, so they are read again only after some seconds; what begins in between may go over the limit.
 */
@Component
class Budget(private val settings: SettingsService, private val usage: Usage) {
    private class Sum(val tokens: Long, val readAt: Long)

    private val sums = ConcurrentHashMap<UUID, Sum>()

    /** Why nothing more may begin; null if there is something left. */
    fun problem(courseId: UUID?): String? = when {
        courseId != null && isUsedUp(settings.get(AiSettings.COURSE_TOKENS_PER_DAY), courseId) ->
            "This course has used up its AI features for now. Try again in a few hours."
        isUsedUp(settings.get(AiSettings.TOTAL_TOKENS_PER_DAY), null) -> "The AI features of MEITREX are used up for now. Try again in a few hours."
        else -> null
    }

    fun requireLeft(courseId: UUID?) {
        problem(courseId)?.let { throw LimitReachedException(it, "AI_BUDGET_REACHED") }
    }

    private fun isUsedUp(limit: Int, courseId: UUID?) = limit > 0 && tokens(courseId) >= limit

    private fun tokens(courseId: UUID?): Long {
        val key = courseId ?: EVERYTHING
        val now = System.nanoTime()
        sums[key]?.takeIf { now - it.readAt < FRESH.toNanos() }?.let { return it.tokens }
        return usage.tokensInLastDay(courseId).also { sums[key] = Sum(it, now) }
    }

    private companion object {
        val EVERYTHING = UUID(0, 0)
        val FRESH: Duration = Duration.ofSeconds(5)
    }
}
