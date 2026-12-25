package de.unistuttgart.iste.meitrex.platform

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.support.ResourcePropertySource

/** Adds the platform defaults below every other source, so the application and module tests share them. */
class PlatformEnvironment : EnvironmentPostProcessor {
    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        environment.propertySources.addLast(ResourcePropertySource("meitrex-platform", ClassPathResource("platform-defaults.properties")))
    }
}
