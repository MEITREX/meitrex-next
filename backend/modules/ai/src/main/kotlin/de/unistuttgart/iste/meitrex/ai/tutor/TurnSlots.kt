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
 *
 * [limit] may change at any time. More places are handed out within a second; with fewer, running turns go on.
 */
internal class TurnSlots(private val limit: () -> Int) {
    private class Waiting(val userId: UUID, val courseId: UUID?) {
        val granted = CompletableFuture<Unit>()
    }

    private var places = 0
    private var used = 0
    private val taken = HashMap<UUID?, Int>()
    private val queue = mutableListOf<Waiting>()

    /** The function that gives the slot back; null if none got free within [patience]. [onWaiting] runs if the user is in the queue already. */
    fun take(userId: UUID, courseId: UUID?, patience: Duration, onWaiting: () -> Nothing): (() -> Unit)? {
        val entry = Waiting(userId, courseId)
        val current = limit() // not while others wait for the lock, since it may ask the database
        val isQueued = synchronized(this) {
            if (queue.any { it.userId == userId }) onWaiting()
            queue += entry
            places = current
            handOut()
            entry in queue
        }
        if (isQueued) {
            try {
                // it may be granted at the last moment
                if (!isGranted(entry, patience) && synchronized(this) { queue.remove(entry) }) return null
            } catch (e: Exception) {
                if (!synchronized(this) { queue.remove(entry) }) release(courseId)
                throw e
            }
        }
        val isReleased = AtomicBoolean()
        return { if (!isReleased.getAndSet(true)) release(courseId) }
    }

    private fun isGranted(entry: Waiting, patience: Duration): Boolean {
        val end = System.nanoTime() + patience.toNanos()
        while (true) {
            val left = Duration.ofNanos(end - System.nanoTime()).toMillis()
            if (left <= 0) return entry.granted.isDone
            try {
                entry.granted.get(left.coerceAtMost(1000), TimeUnit.MILLISECONDS)
                return true
            } catch (_: TimeoutException) {
                val current = limit()
                synchronized(this) {
                    places = current
                    handOut()
                }
            }
        }
    }

    @Synchronized
    private fun release(courseId: UUID?) {
        used--
        taken.compute(courseId) { _, count -> count?.minus(1)?.takeIf { it > 0 } }
        handOut()
    }

    private fun handOut() {
        while (used < places && queue.isNotEmpty()) {
            val next = queue.minBy { taken[it.courseId] ?: 0 }
            queue -= next
            used++
            taken.merge(next.courseId, 1, Int::plus)
            next.granted.complete(Unit)
        }
    }
}
