package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.file.Path
import java.time.Duration

/** Label or annotation on everything an executor creates, with the agent's name, so that it removes only its own leftovers. */
const val AGENT_LABEL = "de.unistuttgart.iste.meitrex.build-agent"
const val JOB_LABEL = "de.unistuttgart.iste.meitrex.build-job"

/** User that runs builds, in every image. */
const val BUILD_USER = 10001L

/** Creates the closed-off environment in which untrusted code runs. Everything else about a build is in [BuildRunner]. */
interface BuildExecutor {
    /** Null if builds can run, otherwise what is wrong. */
    fun problem(): String?

    /** Starts an environment with the content of the tar file [input] at `/input`, read-only, and an empty `/workspace`. */
    fun open(job: BuildProtocol.Job, input: Path): Sandbox

    fun cleanUpOrphans()
}

/** One environment for one build. Closing it stops and removes everything in it. */
interface Sandbox : AutoCloseable {
    /**
     * Runs a command as the build user in `/workspace`. Returns the exit code, or null if it did not end in time.
     * Throws [SandboxEndedException] if the build has destroyed its environment, for example with too many processes.
     */
    fun exec(command: List<String>, output: OutputStream, errors: OutputStream, timeout: Duration): Int?
}

/** The build ended its own environment. That is its failure, not one of the agent. */
class SandboxEndedException : RuntimeException("The build used too many processes or too much memory or space, and was stopped.")

/** The image does not exist or cannot be used: trying again does not help. */
class UnusableImageException(message: String) : RuntimeException(message)

private val FINAL_PULL_PROBLEM = Regex("not found|manifest unknown|name unknown|denied|unauthorized|invalid reference|does not exist|no match(ing manifest)? for", RegexOption.IGNORE_CASE)

/** Tells an image that does not exist from a registry that has a problem now. */
fun isFinalPullProblem(message: String) = FINAL_PULL_PROBLEM.containsMatchIn(message)

/**
 * Keeps the first [limit] bytes and drops the rest, so that a build can print as much as it wants. Several threads may
 * write.
 */
class LimitedOutput(private val limit: Int) : OutputStream() {
    private val content = ByteArrayOutputStream()

    @Volatile
    var isTruncated = false
        private set

    override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)

    @Synchronized
    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        val free = limit - content.size()
        content.write(bytes, offset, minOf(free, length))
        if (length > free) isTruncated = true
    }

    @Synchronized
    fun bytes(): ByteArray = content.toByteArray()

    fun text() = bytes().toString(Charsets.UTF_8) + if (isTruncated) "\n[output truncated]\n" else ""
}

/**
 * First process of a build container. It only waits, restarts its wait when a build kills it and collects ended processes;
 * it ends by itself, so nothing runs on if the agent dies.
 */
fun waitCommand(seconds: Long) = listOf("sh", "-c", "i=0; while [ \$i -lt $seconds ]; do sleep 1; i=\$((i+1)); done")
