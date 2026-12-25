package de.unistuttgart.iste.meitrex.assignment

import de.unistuttgart.iste.meitrex.assignment.core.AssignmentService
import de.unistuttgart.iste.meitrex.assignment.uml.UmlExerciseRepository
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component

@Component
class AssignmentEventListener(private val assignments: AssignmentService, private val umlExercises: UmlExerciseRepository) {
    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation != CrudOperation.DELETE || event.contentIds.isEmpty()) return
        assignments.deleteAll(event.contentIds)
        umlExercises.deleteByAssessmentIds(event.contentIds)
    }
}
