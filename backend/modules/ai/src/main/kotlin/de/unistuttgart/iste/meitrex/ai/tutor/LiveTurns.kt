package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.ai.llm.CancelSignal
import de.unistuttgart.iste.meitrex.generated.dto.TutorCitation
import de.unistuttgart.iste.meitrex.generated.dto.TutorCitationsChecked
import de.unistuttgart.iste.meitrex.generated.dto.TutorStep
import de.unistuttgart.iste.meitrex.generated.dto.TutorStepChanged
import de.unistuttgart.iste.meitrex.generated.dto.TutorTextDelta
import de.unistuttgart.iste.meitrex.generated.dto.TutorTextReset
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurn
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnEvent
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnFinished
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnSnapshot
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component
import reactor.core.publisher.Flux
import reactor.core.publisher.FluxSink
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The state of a running turn in memory. Whoever subscribes gets all of it first and then the changes. */
class LiveTurn(started: TutorTurn) {
    val cancel = CancelSignal()
    val finished = CompletableFuture<TutorTurn>()
    private val lock = Any()
    private var turn = started
    private val text = StringBuilder()
    private var unsent = 0
    private var seq = 0
    private var ended = false
    private val subscribers = mutableListOf<FluxSink<TutorTurnEvent>>()

    fun events(): Flux<TutorTurnEvent> = Flux.create { sink ->
        synchronized(lock) {
            flush()
            sink.next(TutorTurnSnapshot(seq, turn, text.toString()))
            if (ended) {
                sink.complete()
            } else {
                subscribers += sink
                sink.onDispose { synchronized(lock) { subscribers -= sink } }
            }
        }
    }

    /** Sent by the next [flush], so that a fast model does not cause a message per word. */
    fun append(piece: String) = synchronized(lock) {
        if (!finished.isDone) text.append(piece)
    }

    fun flush() = synchronized(lock) {
        if (text.length > unsent) emit { TutorTextDelta(it, text.substring(unsent)) }
        unsent = text.length
    }

    fun textSoFar(): String = synchronized(lock) { text.toString() }

    /** What the model has said was only an announcement of its next tool call. */
    fun resetText() = synchronized(lock) {
        if (text.isEmpty()) return
        text.clear()
        unsent = 0
        emit { TutorTextReset(it) }
    }

    fun step(step: TutorStep) = synchronized(lock) {
        turn = turn.copy(steps = turn.steps.filter { it.id != step.id } + step)
        emit { TutorStepChanged(it, step) }
    }

    fun finish(result: TutorTurn) = synchronized(lock) {
        flush()
        turn = result
        text.clear()
        text.append(result.answer.orEmpty())
        unsent = text.length
        emit { TutorTurnFinished(it, result) }
        finished.complete(result)
    }

    fun citationsChecked(citations: List<TutorCitation>) = synchronized(lock) {
        turn = turn.copy(citations = citations)
        emit { TutorCitationsChecked(it, citations) }
    }

    fun end() = synchronized(lock) {
        ended = true
        subscribers.toList().forEach { it.complete() }
    }

    private fun emit(event: (seq: Int) -> TutorTurnEvent) {
        val next = event(++seq)
        subscribers.toList().forEach { it.next(next) }
    }
}

@Component
class LiveTurns : DisposableBean {
    private val turns = ConcurrentHashMap<UUID, LiveTurn>()
    private val timer = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("tutor-stream").factory())

    init {
        timer.scheduleWithFixedDelay({ turns.values.forEach { it.flush() } }, 60, 60, TimeUnit.MILLISECONDS)
    }

    fun start(turn: TutorTurn): LiveTurn = LiveTurn(turn).also { turns[turn.id] = it }

    operator fun get(turnId: UUID): LiveTurn? = turns[turnId]

    /** A client that subscribes a moment too late still gets the result with its citations; later ones read the database. */
    fun forgetSoon(turnId: UUID) {
        timer.schedule({ turns.remove(turnId) }, REMEMBER.toSeconds(), TimeUnit.SECONDS)
    }

    override fun destroy() {
        turns.values.forEach { it.cancel.cancel() }
        timer.shutdownNow()
    }

    private companion object {
        val REMEMBER: Duration = Duration.ofSeconds(30)
    }
}
