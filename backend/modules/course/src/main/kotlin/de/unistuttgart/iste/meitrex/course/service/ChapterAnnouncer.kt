package de.unistuttgart.iste.meitrex.course.service

import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.course.ANNOUNCE_CHAPTER_START
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Tells members when a chapter opens; its end closes nothing. Each chapter is claimed by the update that finds it, so it is
 * announced once, whichever replica runs first and however long the application was down.
 */
@Component
class ChapterAnnouncer(private val jdbc: JdbcTemplate, private val settings: SettingsService, private val events: DomainEvents) {
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "\${meitrex.course.chapter-announcement-interval:PT5M}")
    @Transactional
    fun announce() {
        // the last column says whether members can see the course now; if not, there is nothing to tell them
        val opened = jdbc.query(
            """update course.chapter ch set start_announced = true from course.course co
               where co.id = ch.course_id and not ch.start_announced and ch.start_date <= now()
               returning ch.course_id, ch.title, ch.end_date > now() and co.published and now() between co.start_date and co.end_date""",
        ) { row, _ -> OpenedChapter(row.getObject(1, UUID::class.java), row.getString(2), visible = row.getBoolean(3)) }
        opened.filter { it.visible && settings.get(ANNOUNCE_CHAPTER_START, it.courseId) }.forEach {
            events.publish(NotificationEvent(it.courseId, emptyList(), ServerSource.CHAPTER, "Chapter open: ${it.title}", "/courses/${it.courseId}", ""))
        }
    }

    private data class OpenedChapter(val courseId: UUID, val title: String, val visible: Boolean)
}
