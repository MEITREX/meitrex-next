package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.slf4j.LoggerFactory
import org.springframework.boot.health.contributor.Health
import org.springframework.boot.health.contributor.HealthIndicator
import org.springframework.context.SmartLifecycle
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteIfExists
import kotlin.io.path.deleteRecursively

private val HEARTBEAT = Duration.ofSeconds(15)
private val RETRY = Duration.ofSeconds(10)

/** Asks the application for jobs and runs them, as many at once as there are slots. */
@Component
class BuildAgent(
    private val properties: AgentProperties,
    private val core: CoreClient,
    private val runner: BuildRunner,
    private val executor: ExecutorHealth,
) : SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    private var running = false
    private val threads = mutableListOf<Thread>()

    /** Threads that wait for a job. An interrupted request could take a job with it that nobody runs. */
    private val claiming: MutableSet<Thread> = ConcurrentHashMap.newKeySet()

    @OptIn(ExperimentalPathApi::class)
    override fun start() {
        properties.temporaryFiles.deleteRecursively()
        running = true
        repeat(properties.slots) { slot -> threads += Thread.ofVirtual().name("build-$slot").start { loop() } }
    }

    /** Running builds are given up and handed back, so that another agent can take them at once. */
    override fun stop() {
        running = false
        threads.filter { it !in claiming }.forEach { it.interrupt() }
        threads.forEach { it.join(Duration.ofSeconds(25)) }
        threads.clear()
    }

    override fun isRunning() = running

    private fun loop() {
        while (running) {
            try {
                if (executor.problem() != null) Thread.sleep(RETRY)
                else claim()?.let(::process)
            } catch (_: InterruptedException) {
                return
            } catch (e: Exception) {
                if (!running) return
                log.warn("Cannot get jobs from the application: {}", e.message)
                try {
                    Thread.sleep(RETRY)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun claim(): BuildProtocol.Job? {
        claiming += Thread.currentThread()
        try {
            return core.claim()
        } finally {
            claiming -= Thread.currentThread()
        }
    }

    fun process(job: BuildProtocol.Job) {
        val state = State()
        val heartbeat = Thread.ofVirtual().start { beat(job, state) }
        val sources = properties.temporaryFile("build-sources", ".zip").also { it.deleteIfExists() }
        try {
            if (!running) throw InterruptedException("The agent stops")
            core.downloadInput(job, sources)
            val result = runner.run(job, sources, onPhase = { state.phase = it; heartbeat.interrupt() }, onSandbox = state::attach)
            if (!state.isCancelled) core.result(job, result)
        } catch (_: LeaseLostException) {
            log.info("Build {} was taken back", job.jobId)
        } catch (e: Exception) {
            if (state.isCancelled) return
            if (running) log.warn("Build {} could not run", job.jobId, e) else Thread.interrupted()
            runCatching { core.failure(job, BuildProtocol.Failure(e.message ?: e.javaClass.simpleName, retryable = e !is UnusableImageException)) }
        } finally {
            state.isDone = true
            heartbeat.interrupt()
            sources.deleteIfExists()
        }
    }

    /** Keeps the lease and reports the phase; an interrupt means that there is a new phase. */
    private fun beat(job: BuildProtocol.Job, state: State) {
        while (!state.isDone) {
            try {
                Thread.sleep(HEARTBEAT)
            } catch (_: InterruptedException) {
                if (state.isDone) return
            }
            try {
                if (!core.heartbeat(job, state.phase)) return state.cancel()
            } catch (e: Exception) {
                if (!state.isDone && !Thread.interrupted()) log.warn("Heartbeat of build {} failed: {}", job.jobId, e.message)
            }
        }
    }

    private class State {
        @Volatile
        var phase: String? = null

        @Volatile
        var isDone = false

        @Volatile
        var isCancelled = false
            private set
        private var sandbox: Sandbox? = null

        @Synchronized
        fun attach(sandbox: Sandbox) {
            this.sandbox = sandbox
            if (isCancelled) sandbox.close()
        }

        @Synchronized
        fun cancel() {
            isCancelled = true
            sandbox?.close()
        }
    }
}

/** Without a working executor the agent takes no jobs and is not ready. */
@Component("executor")
class ExecutorHealth(private val executor: BuildExecutor) : HealthIndicator {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    private var problem: String? = "Not checked yet"

    fun problem(): String? {
        if (problem != null) check()
        return problem
    }

    @Synchronized
    @Scheduled(fixedDelay = 60_000)
    fun check() {
        val now = runCatching { executor.problem() }.getOrElse { it.message ?: it.javaClass.simpleName }
        if (now != problem) if (now == null) log.info("Builds can run") else log.error("Builds cannot run: {}", now)
        problem = now
    }

    @Scheduled(fixedDelay = 300_000)
    fun cleanUp() {
        runCatching { executor.cleanUpOrphans() }.onFailure { log.warn("Could not remove what old builds left behind: {}", it.message) }
    }

    override fun health(): Health = problem?.let { Health.down().withDetail("problem", it).build() } ?: Health.up().build()
}
