package de.unistuttgart.iste.meitrex.ai.llm

import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.fake.FakeOpenAiServer
import de.unistuttgart.iste.meitrex.ai.fake.FakeOpenAiServer.Reply
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Without this, nobody would notice that the probe for real gateways is broken until it is needed. */
class GatewayProbeTest {
    private fun probe(baseUrl: String) = GatewayProbe(AiProperties(enabled = true, baseUrl = baseUrl, models = AiProperties.Models(chat = "chat", embedding = "embed", vision = "vision", rerank = "rerank")))

    @Test
    fun `accepts a gateway that can do everything`(): Unit = FakeOpenAiServer().use { server ->
        server.script += listOf(
            Reply.Text((1..20).joinToString(" ")), Reply.Text((1..20).joinToString(" ")), Reply.ToolCalls("get_weather" to """{"city":"Stuttgart"}"""), Reply.Text("17 degrees and rain."),
            Reply.Text("""{"city":"Paris","population":2100000}"""), Reply.Text("HASHING"),
        )
        val probe = probe(server.baseUrl)
        assertThat(probe.run()).describedAs(probe.report).isTrue()
        assertThat(probe.report).doesNotContain("NOT SUPPORTED").contains("embeddings: ok, 64 dimensions")
        Unit
    }

    @Test
    fun `names what is missing`() {
        FakeOpenAiServer().use { server ->
            server.respond = { if (it.tools.isEmpty()) Reply.Text((1..20).joinToString(" ")) else Reply.Error(400, "tools are not supported") }
            val probe = probe(server.baseUrl)
            assertThat(probe.run()).isFalse()
            assertThat(probe.report).contains("- chat: ok", "- streaming: ok", "- tool calls: NOT SUPPORTED").contains("tools are not supported")
        }
        val probe = probe("http://localhost:1/v1")
        assertThat(probe.run()).isFalse()
        assertThat(probe.report).contains("ConnectException")
    }
}
