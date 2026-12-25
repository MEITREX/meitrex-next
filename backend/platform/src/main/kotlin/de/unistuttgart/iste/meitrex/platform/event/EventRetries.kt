package de.unistuttgart.iste.meitrex.platform.event

import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.modulith.events.AbandonPolicy
import org.springframework.modulith.events.EventPublication
import org.springframework.modulith.events.FailedEventPublications
import org.springframework.modulith.events.ResubmissionOptions
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

@ConfigurationProperties("meitrex.events")
data class EventProperties(
    /** Wait before the first retry of a failed listener; every further wait is four times longer, up to [maxRetryDelay]. */
    val retryDelay: Duration = Duration.ofSeconds(10),
    val maxRetryDelay: Duration = Duration.ofHours(1),
    val maxAttempts: Int = 24,
    /** How long events that were given up stay for the operator. Not for ever, because they contain ids of users. */
    val keepAbandoned: Duration = Duration.ofDays(30),
)

/**
 * Calls listeners again that failed or whose instance died; `spring.modulith.events.staleness` marks the latter as
 * failed. Safe with several replicas, because a publication is claimed in the database before it is sent again.
 */
@Component
class EventRetries(
    private val failed: FailedEventPublications,
    private val properties: EventProperties,
    private val jdbc: JdbcTemplate,
) {
    @Scheduled(fixedDelayString = "\${meitrex.events.retry-delay:10s}")
    fun retry() = failed.resubmit(
        ResubmissionOptions.defaults().withBatchSize(500).withMaxInFlight(500).withMinAge(Duration.ZERO).withFilter(::isDue),
    )

    /** A deletion of user data that did not succeed has to be finished by the operator, so it stays. */
    @Scheduled(cron = "0 50 3 * * *")
    fun deleteAbandoned() {
        jdbc.update(
            "delete from platform.event_publication where status = 'ABANDONED' and publication_date < ? and event_type <> ?",
            OffsetDateTime.now().minus(properties.keepAbandoned), UserDataDeletionEvent::class.java.name,
        )
    }

    private fun isDue(publication: EventPublication): Boolean {
        val wait = generateSequence(properties.retryDelay) { it.multipliedBy(4) }
            .take(publication.completionAttempts.coerceIn(1, 10)).last()
        return publication.lastPublicationDate.plus(minOf(wait, properties.maxRetryDelay)) <= Instant.now()
    }
}

@Configuration
class EventRetryConfiguration(private val properties: EventProperties) {
    /** Abandoned publications stay in the table for the operator; their status is `ABANDONED`. */
    @Bean
    fun abandonAfterMaxAttempts() = AbandonPolicy { publication ->
        if (publication.completionAttempts < properties.maxAttempts) return@AbandonPolicy AbandonPolicy.Decision.RETAIN
        log.error("Gave up on event publication {} after {} attempts", publication.identifier, publication.completionAttempts)
        AbandonPolicy.Decision.ABANDON
    }

    private companion object {
        val log = LoggerFactory.getLogger(EventRetries::class.java)
    }
}
