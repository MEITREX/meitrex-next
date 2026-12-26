package de.unistuttgart.iste.meitrex.contracts.event

import java.util.UUID

/**
 * Tells students about their grade for a content, in the same words whoever grades it. The points are never in the text:
 * others may see the screen. Not for results that students see at once, such as those of a quiz.
 */
class GradeNotifications(private val courseId: UUID, private val contentId: UUID, private val contentName: String, private val link: String) {
    fun graded(studentIds: List<UUID>) = notification("Graded", studentIds)

    /** Whoever has not looked at the first result yet still reads that it is there. */
    fun changed(studentIds: List<UUID>) = notification("Points changed", studentIds).copy(mergedTitle = "Graded: $contentName")

    /** [mergeKey]: whose unread notifications are shown as one. */
    fun notification(news: String, studentIds: List<UUID>, message: String = "", mergeKey: UUID = contentId) = NotificationEvent(
        courseId, studentIds, ServerSource.GRADE, "$news: $contentName", link, message, objectId = contentId, mergeKey = mergeKey,
    )
}
