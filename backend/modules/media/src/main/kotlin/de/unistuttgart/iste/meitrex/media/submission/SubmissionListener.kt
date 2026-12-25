package de.unistuttgart.iste.meitrex.media.submission

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.media.hasJoinedAgain
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component

@Component
class SubmissionListener(private val service: SubmissionService, private val courses: CourseApi) {
    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation == CrudOperation.DELETE) service.deleteAll(emptyList(), event.courseId)
    }

    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) service.deleteAll(event.contentIds)
    }

    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        if (!courses.hasJoinedAgain(event)) service.forgetUser(event.userId, event.courseId)
    }
}
