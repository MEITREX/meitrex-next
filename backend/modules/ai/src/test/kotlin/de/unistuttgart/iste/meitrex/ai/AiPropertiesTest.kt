package de.unistuttgart.iste.meitrex.ai

import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import java.time.Duration

class AiPropertiesTest {
    private fun <T : Any> bind(prefix: String, type: Class<T>, vararg variables: Pair<String, String>): T {
        val environment = StandardEnvironment()
        environment.propertySources.replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, mapOf(*variables)))
        ConfigurationPropertySources.attach(environment)
        return Binder.get(environment).bindOrCreate(prefix, type)
    }

    @Test
    fun `everything can be set by environment variables`() {
        val ai = bind(
            "meitrex.ai", AiProperties::class.java,
            "MEITREX_AI_ENABLED" to "true", "MEITREX_AI_BASE_URL" to "http://gateway/v1", "MEITREX_AI_API_KEY" to "key", "MEITREX_AI_MODELS_CHAT" to "qwen", "MEITREX_AI_EMBEDDING_DIMENSIONS" to "1024",
            "MEITREX_AI_EMBEDDING_QUERY_PREFIX" to "query: ", "MEITREX_AI_TRANSCRIPTION_TIMESTAMPS" to "false", "MEITREX_AI_TIMEOUTS_TURN" to "90s",
            "MEITREX_AI_TUTOR_MAX_ROUNDS" to "3", "MEITREX_AI_TIMEOUTS_PLACE" to "5s", "MEITREX_AI_INGESTION_FILE_WORKERS" to "1", "MEITREX_AI_BACKGROUND" to "false",
        )
        assertThat(ai.enabled).isTrue()
        assertThat(ai.baseUrl).isEqualTo("http://gateway/v1")
        assertThat(ai.apiKey).isEqualTo("key")
        assertThat(ai.models.chat).isEqualTo("qwen")
        assertThat(ai.embeddingDimensions).isEqualTo(1024)
        assertThat(ai.embeddingQueryPrefix).startsWith("query:")
        assertThat(ai.transcriptionTimestamps).isFalse()
        assertThat(ai.timeouts.turn).isEqualTo(Duration.ofSeconds(90))
        assertThat(ai.tutor.maxRounds).isEqualTo(3)
        assertThat(ai.timeouts.place).isEqualTo(Duration.ofSeconds(5))
        assertThat(ai.ingestion.fileWorkers).isEqualTo(1)
        assertThat(ai.background).isFalse()
        assertThat(ai.tasks["uml-feedback"]).isEqualTo(ModelRole.CHAT)
        val docproc = bind("meitrex.docproc", DocprocProperties::class.java, "MEITREX_DOCPROC_ENABLED" to "false", "MEITREX_DOCPROC_URL" to "http://d", "MEITREX_DOCPROC_TOKEN" to "t", "MEITREX_DOCPROC_MATCH_MIN_INLIERS" to "60", "MEITREX_DOCPROC_MAX_DOCUMENT_MB" to "500")
        assertThat(listOf(docproc.enabled, docproc.url, docproc.token, docproc.matchMinInliers, docproc.maxDocumentMb)).containsExactly(false, "http://d", "t", 60, 500)
    }

    @Test
    fun `AI needs an address`() {
        assertThatThrownBy { AiProperties(enabled = true) }.hasMessageContaining("base-url")
        assertThat(AiProperties().enabled).isFalse()
    }
}
