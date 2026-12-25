package de.unistuttgart.iste.meitrex.ai.tutor

import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The turns that may run at the same time. When all are taken, the next free one goes to the course that has the fewest, and
 * within a course to whoever came first: a busy course gets everything the others leave, but does not keep them waiting.
 */
internal class TurnSlots(private var free: Int) {
    private class Waiting(val userId: UUID, val courseId: UUID?) {
        val granted = CompletableFuture<Unit>()
    }

    private val taken = HashMap<UUID?, Int>()
    private val queue = mutableListOf<Waiting>()

    /** The function that gives the slot back; null if none got free within [patience]. [onWaiting] runs if the user is in the queue already. */
    fun take(userId: UUID, courseId: UUID?, patience: Duration, onWaiting: () -> Nothing): (() -> Unit)? {
        val entry = Waiting(userId, courseId)
        val isQueued = synchronized(this) {
            if (queue.any { it.userId == userId }) onWaiting()
            queue += entry
            handOut()
            entry in queue
        }
        if (isQueued) {
            try {
                entry.granted.get(patience.toMillis(), TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // it may have been granted at the last moment
                if (synchronized(this) { queue.remove(entry) }) return null
            } catch (e: InterruptedException) {
                if (!synchronized(this) { queue.remove(entry) }) release(courseId)
                throw e
            }
        }
        val isReleased = AtomicBoolean()
        return { if (!isReleased.getAndSet(true)) release(courseId) }
    }

    @Synchronized
    private fun release(courseId: UUID?) {
        free++
        taken.compute(courseId) { _, count -> count?.minus(1)?.takeIf { it > 0 } }
        handOut()
    }

    private fun handOut() {
        while (free > 0 && queue.isNotEmpty()) {
            val next = queue.minBy { taken[it.courseId] ?: 0 }
            queue -= next
            free--
            taken.merge(next.courseId, 1, Int::plus)
            next.granted.complete(Unit)
        }
    }
}
