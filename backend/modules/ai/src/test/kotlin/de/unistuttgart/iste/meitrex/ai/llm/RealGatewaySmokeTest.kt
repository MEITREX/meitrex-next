package de.unistuttgart.iste.meitrex.ai.llm

import de.unistuttgart.iste.meitrex.ai.AiProperties
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment

/**
 * Asks a real gateway, configured by the same variables as the application (MEITREX_AI_BASE_URL, MEITREX_AI_API_KEY,
 * MEITREX_AI_MODELS_CHAT, ...), and prints what it can do.
 */
@EnabledIfEnvironmentVariable(named = "MEITREX_AI_BASE_URL", matches = ".+")
class RealGatewaySmokeTest {
    @Test
    fun `the gateway can do what the tutor needs`() {
        val environment = StandardEnvironment()
        environment.propertySources.addFirst(MapPropertySource("switched on", mapOf("meitrex.ai.enabled" to "true")))
        ConfigurationPropertySources.attach(environment)
        val properties = Binder.get(environment).bindOrCreate("meitrex.ai", AiProperties::class.java)
        assertThat(properties.models.chat).describedAs("MEITREX_AI_MODELS_CHAT").isNotBlank()
        val probe = GatewayProbe(properties)
        val sufficient = probe.run()
        println("Gateway ${properties.baseUrl}\n${probe.report}")
        assertThat(sufficient).describedAs(probe.report).isTrue()
    }
}
