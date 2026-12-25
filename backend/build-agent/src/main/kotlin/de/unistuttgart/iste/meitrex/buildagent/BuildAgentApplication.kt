package de.unistuttgart.iste.meitrex.buildagent

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
class BuildAgentApplication

fun main(args: Array<String>) {
    runApplication<BuildAgentApplication>(*args)
}
