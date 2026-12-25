package de.unistuttgart.iste.meitrex.platform

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler

/** Brings the platform into the application and into every module test without an import. */
@AutoConfiguration
@ComponentScan(nameGenerator = FullyQualifiedAnnotationBeanNameGenerator::class) // as in the application, which scans this package too
@ConfigurationPropertiesScan
@EnableAsync
@EnableScheduling
class PlatformAutoConfiguration {
    /** With virtual threads, Spring would run all jobs with a fixed delay on one thread, where a slow one holds up the rest. */
    @Bean
    fun taskScheduler() = ThreadPoolTaskScheduler().apply {
        poolSize = 16
        setVirtualThreads(true)
        setThreadNamePrefix("job-")
    }
}
