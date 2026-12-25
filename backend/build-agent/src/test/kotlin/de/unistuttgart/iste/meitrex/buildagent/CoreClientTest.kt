package de.unistuttgart.iste.meitrex.buildagent

import com.sun.net.httpserver.HttpServer
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonMapperBuilder
import tools.jackson.module.kotlin.readValue
import java.net.InetSocketAddress
import java.util.UUID

class CoreClientTest {
    @Test
    fun `files of builds that an agent left when it died are deleted at the start`() {
        val properties = AgentProperties(name = "test/${UUID.randomUUID()}", slots = 0)
        val other = AgentProperties(name = properties.name + "-2").temporaryFile("build-input")
        val left = properties.temporaryFile("build-sources", ".zip")
        val agent = BuildAgent(properties, mockk(), mockk(), mockk())
        agent.start()
        agent.stop()
        assertThat(left).doesNotExist()
        assertThat(other).exists()
        AgentProperties(name = properties.name + "-2").temporaryFiles.toFile().deleteRecursively()
    }

    @Test
    fun `a result is made to fit, tests come first`() {
        val received = mutableListOf<ByteArray>()
        val core = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                received += exchange.requestBody.readAllBytes()
                exchange.sendResponseHeaders(204, -1)
                exchange.close()
            }
            start()
        }
        val job = BuildProtocol.Job(UUID.randomUUID(), "lease", "image", emptyList(), BuildProtocol.Network.NONE, 60, 1000, 64)
        // control characters take six bytes each in JSON
        val message = "\u0001".repeat(BuildProtocol.MAX_MESSAGE_LENGTH)
        val tests = List(BuildProtocol.MAX_TESTS) { BuildProtocol.Test("Test.t$it", BuildProtocol.TestOutcome.FAILED, message, 1) }
        val phases = List(10) { BuildProtocol.PhaseResult("phase-$it", 0, 1, "\u0001".repeat(1024 * 1024)) }
        try {
            val client = CoreClient(AgentProperties(coreUrl = "http://127.0.0.1:${core.address.port}"))
            client.result(job, BuildProtocol.Result(BuildProtocol.Outcome.SUCCEEDED, phases, tests, truncated = false))
            client.result(job, BuildProtocol.Result(BuildProtocol.Outcome.SUCCEEDED, phases.take(1), tests.take(1), truncated = false))
        } finally {
            core.stop(0)
        }
        assertThat(received).allSatisfy { assertThat(it.size).isLessThanOrEqualTo(BuildProtocol.MAX_RESULT_BYTES) }
        val (large, small) = received.map { jacksonMapperBuilder().build().readValue<BuildProtocol.Result>(it) }
        assertThat(large.tests.map { it.name to it.outcome }).isEqualTo(tests.map { it.name to it.outcome })
        assertThat(large.truncated).isTrue()
        assertThat(small.tests.single().message).isEqualTo(message)
        assertThat(small.truncated).isFalse()
    }
}
