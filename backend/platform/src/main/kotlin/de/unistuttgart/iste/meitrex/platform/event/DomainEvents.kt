package de.unistuttgart.iste.meitrex.platform.event

import de.unistuttgart.iste.meitrex.contracts.event.DomainEvent
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * Publishes events to the other modules. The event is stored with the current transaction (or a new one if there is
 * none), so listeners see it exactly when the change itself is committed.
 */
@Component
class DomainEvents(private val publisher: ApplicationEventPublisher, private val transaction: TransactionTemplate) {
    fun publish(event: DomainEvent) {
        transaction.executeWithoutResult { publisher.publishEvent(event) }
    }
}
