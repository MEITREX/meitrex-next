package de.unistuttgart.iste.meitrex.notification

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationsWithdrawnEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Course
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

/** Those named may have left since, and the link would lead nowhere. */
private val PERSONAL_SOURCES = setOf(ServerSource.MENTION, ServerSource.REPLY, ServerSource.GRADE)

/** Events that failed are repeated for about a day. */
private const val DAYS_OF_REPETITION = 3L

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
        val course = event.courseId?.let {
            try {
                courses.courseById(it)
            } catch (_: EntityNotFoundException) {
                return // deleted in the meantime, so the link leads nowhere
            }
        }
        notify(event, course)
    }

    private fun notify(event: NotificationEvent, course: Course?) {
        val candidates = when {
            event.userIds.isEmpty() -> course?.let(::membersToTell).orEmpty()
            course != null && event.serverSource in PERSONAL_SOURCES -> event.userIds intersect membersToTell(course).toSet()
            else -> event.userIds
        }.distinct()
        val recipients = if (event.serverSource in settings.get(SOURCES, event.courseId)) candidates.filterWanting(event.serverSource) else emptyList()
        event.otherwise?.let { other ->
            val others = other.userIds intersect (candidates - recipients.toSet()).toSet()
            if (others.isNotEmpty()) notify(other.copy(userIds = others.toList()), course)
        }
        if (recipients.isEmpty()) return

        val title = event.title.ifBlank { "Notification" }.inCourse(course)
        val stored = repository.insert(event.copy(mergedTitle = event.mergedTitle?.inCourse(course)), title, event.link?.takeIf(::isWithinMeitrex) ?: "/", recipients)
        if (stored) repository.signal(event.eventId)
    }

    private fun String.inCourse(course: Course?) = if (course == null) this else "[${course.title}] $this"

    @ApplicationModuleListener
    fun on(event: NotificationsWithdrawnEvent) = repository.withdraw(event.objectIds, event.userIds, event.timestamp)

    /** Nobody can open it any more. */
    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) repository.withdraw(event.contentIds, null, OffsetDateTime.now())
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
        val now = OffsetDateTime.now()
        repository.deleteOlderThan(now.minusDays(settings.get(RETENTION_DAYS).toLong()))
        repository.forgetWithdrawalsBefore(now.minusDays(DAYS_OF_REPETITION))
    }

    /** Who has not decided is notified. */
    private fun List<UUID>.filterWanting(source: ServerSource): List<UUID> {
        if (isEmpty()) return this
        val userSettings = users.settings(this)
        check(userSettings.size == size) { "Expected settings of $size users, got ${userSettings.size}" }
        return zip(userSettings).filter { (_, settings) ->
            val choices = settings.notification
            when (source) {
                in GAMIFICATION_SOURCES -> choices?.gamification
                ServerSource.MENTION -> choices?.mention
                ServerSource.REPLY -> choices?.reply
                ServerSource.GRADE -> choices?.grade
                else -> choices?.lecture
            } != false
        }.map { (user, _) -> user }
    }
}
