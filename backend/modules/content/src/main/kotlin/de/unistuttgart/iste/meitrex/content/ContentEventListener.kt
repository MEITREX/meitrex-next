package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.content.service.ContentService
import de.unistuttgart.iste.meitrex.content.service.ProgressService
import de.unistuttgart.iste.meitrex.content.service.SectionService
import de.unistuttgart.iste.meitrex.contracts.event.ChapterChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component

@Component
class ContentEventListener(
    private val contents: ContentService,
    private val sections: SectionService,
    private val progress: ProgressService,
) {
    @ApplicationModuleListener
    fun onContentProgressed(event: ContentProgressedEvent) {
        progress.record(event)
    }

    @ApplicationModuleListener
    fun onChapterChanged(event: ChapterChangeEvent) {
        if (event.operation != CrudOperation.DELETE) return
        contents.deleteOfChapters(event.chapterIds)
        sections.deleteOfChapters(event.chapterIds)
    }

    @ApplicationModuleListener
    fun onCourseChanged(event: CourseChangeEvent) {
        if (event.operation != CrudOperation.DELETE) return
        contents.deleteOfCourse(event.courseId)
        sections.deleteOfCourse(event.courseId)
    }

    @ApplicationModuleListener
    fun onItemChanged(event: ItemChangeEvent) {
        if (event.operation == CrudOperation.DELETE) contents.deleteItem(event.itemId)
    }
}
