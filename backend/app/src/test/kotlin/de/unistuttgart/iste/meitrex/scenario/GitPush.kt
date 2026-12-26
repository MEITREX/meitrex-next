package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import java.net.URI
import java.nio.file.Files
import java.util.Base64
import java.util.UUID

/** Hands in with the real git, as the owner of [repository]. */
fun Client.push(app: Meitrex, repository: UUID) {
    val credential = run("""mutation { gitCredential(repositoryId: "$repository") { username token cloneUrl } }""")["gitCredential"]
    val authorization = Base64.getEncoder().encodeToString("${credential.text("/username")}:${credential.text("/token")}".toByteArray())
    val directory = Files.createTempDirectory("meitrex-clone")
    fun git(vararg arguments: String) {
        val process = ProcessBuilder("git", *arguments).directory(directory.toFile()).redirectErrorStream(true).apply {
            environment() += mapOf(
                "GIT_CONFIG_GLOBAL" to "/dev/null", "GIT_CONFIG_NOSYSTEM" to "1", "GIT_TERMINAL_PROMPT" to "0",
                "GIT_CONFIG_COUNT" to "1", "GIT_CONFIG_KEY_0" to "http.extraHeader", "GIT_CONFIG_VALUE_0" to "Authorization: Basic $authorization",
                "GIT_AUTHOR_NAME" to "${person.firstName} ${person.lastName}", "GIT_AUTHOR_EMAIL" to person.email,
                "GIT_COMMITTER_NAME" to "${person.firstName} ${person.lastName}", "GIT_COMMITTER_EMAIL" to person.email,
            )
        }.start()
        val output = process.inputReader().readText()
        assertThat(process.waitFor()).describedAs("git ${arguments.first()}: $output").isZero()
    }
    git("clone", "--quiet", "http://localhost:${app.port}${URI(credential.text("/cloneUrl")).path}", ".") // the port was not known at the start
    Files.writeString(directory.resolve("AUTHOR.txt"), "${person.firstName} ${person.lastName}")
    git("add", ".")
    git("commit", "--quiet", "--message", "Solution of ${person.firstName}")
    git("push", "--quiet", "origin", "HEAD")
    directory.toFile().deleteRecursively()
}
