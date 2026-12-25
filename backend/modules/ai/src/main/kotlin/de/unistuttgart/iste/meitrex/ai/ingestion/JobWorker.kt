package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.llm.LlmException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

interface JobHandler {
    val kind: JobKind
    fun run(job: Job)
}

/** Ends the current attempt of a job in a defined way. */
class JobFailure(val code: String, message: String?, val retryable: Boolean, val delay: Duration? = null, val counts: Boolean = true, cause: Throwable? = null) :
    RuntimeException(message, cause)

@Component
class JobWorker(private val queue: JobQueue, private val properties: AiProperties, handlers: List<JobHandler>) : DisposableBean {
    private val log = LoggerFactory.getLogger(javaClass)
    private val handlers = handlers.associateBy { it.kind }
    private val heavySlots = Semaphore(properties.ingestion.fileWorkers)
    private val lightSlots = Semaphore(properties.ingestion.lightWorkers)
    private val heartbeats = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("ai-job-heartbeat").factory())

    @Scheduled(fixedDelayString = "\${meitrex.ai.ingestion.poll-interval:PT1S}")
    fun poll() {
        if (!properties.background) return
        start(heavy = true, heavySlots)
        start(heavy = false, lightSlots)
    }

    private fun start(heavy: Boolean, slots: Semaphore) {
        while (slots.tryAcquire()) {
            val job = try {
                queue.claim(heavy)
            } catch (e: Exception) {
                slots.release()
                throw e
            }
            if (job == null) return slots.release()
            Thread.ofVirtual().name("ai-job-${job.kind.name.lowercase()}").start {
                try {
                    run(job)
                } finally {
                    slots.release()
                }
            }
        }
    }

    /** Works on everything that is due, in the calling thread, and returns how many jobs that were. */
    fun runDue(): Int = generateSequence { queue.claim(heavy = false) ?: queue.claim(heavy = true) }.onEach(::run).count()

    private fun run(job: Job) {
        val heartbeat = heartbeats.scheduleWithFixedDelay({ runCatching { queue.extendLease(job) } }, 20, 20, TimeUnit.SECONDS)
        try {
            handlers.getValue(job.kind).run(job)
            queue.finish(job)
        } catch (_: LeaseLostException) {
            log.info("Job {} {} was taken over by another worker", job.kind, job.subjectId)
        } catch (e: Throwable) { // also lack of memory: otherwise the job would wait for the end of its lease
            val failure = e.toJobFailure()
            log.warn("Job {} {} failed in attempt {}: {}", job.kind, job.subjectId, job.attempt, failure.code, e.takeIf { failure.code == UNEXPECTED })
            if (failure.retryable) queue.retry(job, failure.code, failure.message, failure.delay, failure.counts) else queue.fail(job, failure.code, failure.message)
        } finally {
            heartbeat.cancel(false)
        }
    }

    override fun destroy() {
        heartbeats.shutdownNow()
    }
}

private const val UNEXPECTED = "INTERNAL"

fun Throwable.toJobFailure(): JobFailure = when (this) {
    is JobFailure -> this
    is LlmException -> when (kind) {
        // not the fault of the job: wait until an operator has corrected it
        LlmException.Kind.MISCONFIGURED -> JobFailure("MODEL_$kind", message, retryable = true, Duration.ofMinutes(5), counts = false, this)
        LlmException.Kind.BUDGET -> JobFailure("MODEL_$kind", message, retryable = true, Duration.ofMinutes(15), counts = false, this)
        else -> JobFailure("MODEL_$kind", message, kind.retryable, retryAfter, cause = this)
    }
    is DocprocException -> JobFailure(code, message, retryable, retryAfter, counts = code != "BUSY", this)
    else -> JobFailure(UNEXPECTED, "${javaClass.simpleName}: $message", retryable = true, cause = this)
}
