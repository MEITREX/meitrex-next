package de.unistuttgart.iste.meitrex.ai.tutor

import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class TurnSlotsTest {
    private val busy = UUID.randomUUID()
    private val quiet = UUID.randomUUID()

    private fun TurnSlots.take(course: UUID?, user: UUID = UUID.randomUUID(), patience: Long = 5000) = take(user, course, Duration.ofMillis(patience)) { error("waiting already") }

    @Test
    fun `a free slot goes to the course that has the fewest`() {
        val slots = TurnSlots { 3 }
        val running = List(3) { slots.take(busy)!! }
        val served = CopyOnWriteArrayList<String>()
        fun waitFor(name: String, course: UUID?) {
            val thread = Thread.ofVirtual().start { slots.take(course)!!; served += name }
            await().until { thread.state == Thread.State.TIMED_WAITING }
        }
        waitFor("busy 1", busy)
        waitFor("busy 2", busy)
        waitFor("quiet", quiet)
        running.forEachIndexed { index, release ->
            release()
            release() // the second time does nothing
            await().until { served.size == index + 1 }
        }
        assertThat(served).containsExactly("quiet", "busy 1", "busy 2")
        assertThat(slots.take(quiet, patience = 50) == null).isTrue()
    }

    @Test
    fun `one course may use everything, and each user waits once`() {
        val slots = TurnSlots { 2 }
        val release = List(2) { slots.take(busy)!! }.first()
        val user = UUID.randomUUID()
        val thread = Thread.ofVirtual().start { slots.take(busy, user) }
        await().until { thread.state == Thread.State.TIMED_WAITING }
        assertThat(runCatching { slots.take(quiet, user) }.exceptionOrNull()).hasMessage("waiting already")
        release()
        thread.join(5000)
        assertThat(thread.isAlive).isFalse()
    }

    @Test
    fun `more places reach those who wait, fewer leave running turns alone`() {
        var limit = 2
        val slots = TurnSlots { limit }
        val running = List(2) { slots.take(busy)!! }
        val waiting = CompletableFuture.supplyAsync { slots.take(quiet)!! }
        limit = 3
        val third = waiting.get(3, TimeUnit.SECONDS)
        limit = 1
        running.forEach { it() }
        assertThat(slots.take(quiet, patience = 50) == null).describedAs("one is still running").isTrue()
        third()
        assertThat(slots.take(quiet, patience = 50) == null).isFalse()
    }
}
