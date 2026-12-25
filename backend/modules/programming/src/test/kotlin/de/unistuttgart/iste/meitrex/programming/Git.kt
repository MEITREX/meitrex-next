package de.unistuttgart.iste.meitrex.programming

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** The real git command line client, without the settings and stored passwords of whoever runs the tests. */
class Git(val directory: Path) {
    data class Outcome(val exitCode: Int, val output: String)

    fun run(vararg arguments: String): Outcome {
        val process = ProcessBuilder(
            "git", "-c", "credential.helper=", "-c", "user.name=Somebody", "-c", "user.email=somebody@example.org", "-c", "commit.gpgsign=false", *arguments,
        ).directory(directory.toFile()).redirectErrorStream(true).apply {
            environment() += mapOf("GIT_TERMINAL_PROMPT" to "0", "GIT_CONFIG_GLOBAL" to "/dev/null", "GIT_CONFIG_NOSYSTEM" to "1", "LC_ALL" to "C")
        }.start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(60, TimeUnit.SECONDS)) { "git hangs" }
        return Outcome(process.exitValue(), output)
    }

    fun ok(vararg arguments: String): String = run(*arguments).also { check(it.exitCode == 0) { it.output } }.output.trim()

    fun commit(vararg files: Pair<String, String>): String {
        files.forEach { (path, content) -> directory.resolve(path).apply { parent.createDirectories() }.writeText(content) }
        ok("add", "-A")
        ok("commit", "-m", "Work")
        return ok("rev-parse", "HEAD")
    }

    fun push(vararg arguments: String = arrayOf("origin", "HEAD:main")) = run("push", *arguments)

    companion object {
        fun tryClone(url: String): Pair<Git, Outcome> {
            val parent = Files.createTempDirectory("meitrex-clone")
            val outcome = Git(parent).run("clone", url, "work")
            return Git(parent.resolve("work")) to outcome
        }

        fun clone(url: String): Git = tryClone(url).let { (git, outcome) -> git.also { check(outcome.exitCode == 0) { outcome.output } } }
    }
}
