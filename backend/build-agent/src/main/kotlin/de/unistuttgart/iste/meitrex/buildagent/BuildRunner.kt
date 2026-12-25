package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.springframework.stereotype.Component
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.zip.ZipInputStream
import kotlin.io.path.deleteIfExists
import kotlin.io.path.outputStream

internal const val MAX_LOG = 1024 * 1024
private const val MAX_RESULTS = 25 * 1024 * 1024

/** From here on an exit code means that a signal ended the program, or that a script calls its own results unusable. */
private const val KILLED = 128
private const val MAX_INPUT = 1024L * 1024 * 1024
private val COLLECT_TIMEOUT = Duration.ofSeconds(30)
private val RESULT_PATH = Regex("[A-Za-z0-9_*./-]+")

/** Runs the phases of a build in a sandbox and reads its results. The same for all executors. */
@Component
class BuildRunner(private val executor: BuildExecutor, private val properties: AgentProperties) {
    /** [onPhase] is told what is running; [onSandbox] receives the sandbox so that a cancelled build can be stopped. */
    fun run(job: BuildProtocol.Job, sources: Path, onPhase: (String) -> Unit, onSandbox: (Sandbox) -> Unit): BuildProtocol.Result {
        if (job.network != BuildProtocol.Network.NONE && !properties.allowEgress) throw UnusableImageException("This agent does not allow builds to use the internet.")
        require(job.phases.flatMap { it.resultPaths }.all { RESULT_PATH.matches(it) && ".." !in it }) { "Unsafe result path" }
        val input = properties.temporaryFile("build-input", ".tar")
        try {
            input.outputStream().use { writeInput(job, sources, it) }
            onPhase("prepare")
            return executor.open(job, input).use { sandbox ->
                onSandbox(sandbox)
                runPhases(job, sandbox, onPhase)
            }
        } finally {
            input.deleteIfExists()
        }
    }

    private fun runPhases(job: BuildProtocol.Job, sandbox: Sandbox, onPhase: (String) -> Unit): BuildProtocol.Result {
        val deadline = System.nanoTime() + Duration.ofSeconds(job.timeoutSeconds.toLong()).toNanos()
        fun remaining() = Duration.ofNanos((deadline - System.nanoTime()).coerceAtLeast(1))

        val done = mutableListOf<BuildProtocol.PhaseResult>()
        try {
            return runPhases(job, sandbox, onPhase, done, ::remaining)
        } catch (e: SandboxEndedException) {
            if (done.isEmpty()) done += BuildProtocol.PhaseResult(job.phases.first().name, null, 0, "")
            return failed(done, e.message)
        }
    }

    private fun runPhases(
        job: BuildProtocol.Job, sandbox: Sandbox, onPhase: (String) -> Unit, done: MutableList<BuildProtocol.PhaseResult>, remaining: () -> Duration,
    ): BuildProtocol.Result {
        for ((index, phase) in job.phases.withIndex()) {
            onPhase(phase.name)
            val log = LimitedOutput(MAX_LOG)
            val start = System.nanoTime()
            val exitCode = sandbox.exec(listOf("sh", "/input/run/$index.sh"), log, log, remaining())
            done += BuildProtocol.PhaseResult(phase.name, exitCode, Duration.ofNanos(System.nanoTime() - start).toMillis(), log.text())
            if (exitCode == null) return BuildProtocol.Result(BuildProtocol.Outcome.TIMED_OUT, done, emptyList(), log.isTruncated)
            stopLeftovers(sandbox)
            // a phase with tests may fail: its result files say what went wrong
            if (exitCode != 0 && phase.resultPaths.isEmpty()) return failed(done, null)
            // whoever ended the test runner may also have written the result files
            if (exitCode !in 0..<KILLED) return failed(done, "The tests were ended from outside, exit code $exitCode. Their results are not used.")
        }

        val results = collect(sandbox, job.phases.flatMap { it.resultPaths })
        if (results.problem != null || results.tests.isEmpty()) return failed(done, results.problem ?: "No test results were found.")
        return BuildProtocol.Result(BuildProtocol.Outcome.SUCCEEDED, done, results.tests, results.truncated)
    }

    private fun failed(done: List<BuildProtocol.PhaseResult>, reason: String?): BuildProtocol.Result {
        val phases = if (reason == null) done else done.dropLast(1) + done.last().let { it.copy(log = it.log + "\n[$reason]\n") }
        return BuildProtocol.Result(BuildProtocol.Outcome.BUILD_FAILED, phases, emptyList(), truncated = false)
    }

    /** Nothing that a phase left running may touch the next phase or the results. */
    private fun stopLeftovers(sandbox: Sandbox) {
        val ignored = LimitedOutput(0)
        repeat(2) { sandbox.exec(listOf("sh", "-c", "kill -9 -1"), ignored, ignored, COLLECT_TIMEOUT) }
    }

    /** Fetches only regular files that match the paths; the archive is read as hostile input. */
    private fun collect(sandbox: Sandbox, paths: List<String>): TestResults {
        if (paths.isEmpty()) return TestResults(emptyList(), truncated = false)
        val conditions = paths.joinToString(" -o ") { "-path './$it'" }
        // one file more than allowed, so that too many are noticed; a line break in a name would be read as two names
        val archive = LimitedOutput(MAX_RESULTS)
        sandbox.exec(
            listOf("sh", "-c", "cd /workspace && find . -type f \\( $conditions \\) ! -path '*\n*' | sort | head -n ${MAX_FILES + 1} | tar -cf - -T -"),
            archive, LimitedOutput(0), COLLECT_TIMEOUT,
        )
        return readResults(archive.bytes(), paths, archive.isTruncated)
    }

    /** `/input/work` is copied to the workspace by the first phase; `/input/run` has the scripts. Builds cannot change either. */
    private fun writeInput(job: BuildProtocol.Job, sources: Path, target: OutputStream) = TarArchiveOutputStream(target).use { tar ->
        tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
        tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
        val directories = mutableSetOf<String>()
        fun addDirectory(path: String) {
            if (path.isEmpty() || !directories.add(path)) return
            addDirectory(path.substringBeforeLast('/', ""))
            tar.putArchiveEntry(TarArchiveEntry("$path/").apply { mode = 0b111_101_101 })
            tar.closeArchiveEntry()
        }
        fun add(path: String, size: Long, content: InputStream) {
            addDirectory(path.substringBeforeLast('/', ""))
            tar.putArchiveEntry(TarArchiveEntry(path).apply { this.size = size; mode = 0b110_100_100 })
            content.copyTo(tar)
            tar.closeArchiveEntry()
        }

        addDirectory("work")
        job.phases.forEachIndexed { index, phase ->
            val prepare = if (index == 0) "cp -R /input/work/. /workspace/ || exit 1\n" else ""
            val script = "cd /workspace || exit 1\n$prepare${phase.script}\n".toByteArray()
            add("run/$index.sh", script.size.toLong(), script.inputStream())
        }
        var total = 0L
        // the size of an entry is known only after it was read, but a tar needs it first
        val buffer = properties.temporaryFile("build-file")
        try {
            ZipInputStream(Files.newInputStream(sources)).use { zip ->
                generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { entry ->
                    val size = buffer.outputStream().use { zip.copyTo(it) }
                    total += size
                    check(total <= MAX_INPUT) { "The files of the build are too large" }
                    Files.newInputStream(buffer).use { add("work/${entry.name}", size, it) }
                }
            }
        } finally {
            buffer.deleteIfExists()
        }
    }
}
