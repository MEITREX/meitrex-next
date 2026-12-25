package de.unistuttgart.iste.meitrex.notification

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.NotificationData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.EntityNotFoundException
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

private val GAMIFICATION_SOURCES = setOf(ServerSource.GAMIFICATION, ServerSource.REWARD, ServerSource.SKILL)

/** Turns events into stored notifications for the users who want them. */
@Component
class Notifier(
    private val repository: NotificationRepository,
    private val courses: CourseApi,
    private val users: UserApi,
    private val settings: SettingsService,
) {
    @ApplicationModuleListener
    fun on(event: NotificationEvent) {
        if (event.serverSource !in settings.get(SOURCES, event.courseId)) return
        val course = event.courseId?.let {
            try {
                courses.courseById(it)
            } catch (_: EntityNotFoundException) {
                return // deleted in the meantime, so the link leads nowhere
            }
        }
        val candidates = event.userIds.ifEmpty { course?.let(::membersToTell).orEmpty() }
        val recipients = candidates.distinct().filterWanting(event.serverSource)
        if (recipients.isEmpty()) return

        val title = event.title.ifBlank { "Notification" }
        val notification = NotificationData(
            id = event.eventId,
            title = if (course == null) title else "[${course.title}] $title",
            description = event.message,
            href = event.link?.takeIf(::isWithinMeitrex) ?: "/",
            createdAt = event.timestamp,
            read = false,
        )
        if (repository.insert(notification, event.courseId, recipients)) repository.signal(notification.id)
    }

    /** People trust these links. Browsers read two slashes, or a backslash instead, as the address of another site. */
    private fun isWithinMeitrex(link: String) = link.startsWith("/") && !link.startsWith("//") && '\\' !in link && link.none(Char::isISOControl)

    /** The links into a deleted course lead nowhere. */
    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation == CrudOperation.DELETE) repository.deleteByCourse(event.courseId)
    }

    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        val joinedAgain = event.courseId != null && courses.membershipsOfUser(event.userId).any { it.courseId == event.courseId }
        if (!joinedAgain) repository.deleteOfUser(event.userId, event.courseId)
    }

    /** Students cannot follow the link while the course is closed to them; the rule is that of `requireAccessToCourse`. */
    private fun membersToTell(course: Course): List<UUID> {
        val now = OffsetDateTime.now()
        val open = course.published && !course.startDate.isAfter(now) && !course.endDate.isBefore(now)
        return courses.membershipsInCourse(course.id).filter { open || it.role != UserRoleInCourse.STUDENT }.map { it.userId }
    }

    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    fun deleteOld() {
        repository.deleteOlderThan(OffsetDateTime.now().minusDays(settings.get(RETENTION_DAYS).toLong()))
    }

    /** Who has not decided is notified. */
    private fun List<UUID>.filterWanting(source: ServerSource): List<UUID> {
        if (isEmpty()) return this
        val userSettings = users.settings(this)
        check(userSettings.size == size) { "Expected settings of $size users, got ${userSettings.size}" }
        return zip(userSettings).filter { (_, settings) ->
            val choice = if (source in GAMIFICATION_SOURCES) settings.notification?.gamification else settings.notification?.lecture
            choice != false
        }.map { (user, _) -> user }
    }
}
