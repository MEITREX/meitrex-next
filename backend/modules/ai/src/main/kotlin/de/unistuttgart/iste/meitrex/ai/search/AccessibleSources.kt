package de.unistuttgart.iste.meitrex.ai.search

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import org.springframework.stereotype.Component
import java.util.UUID

/** What one user may read right now. */
class Accessible(
    val contentIds: Set<UUID>,
    /** For each readable media record the contents it can be opened in. */
    val contentsOfRecord: Map<UUID, Set<UUID>>,
) {
    val recordIds get() = contentsOfRecord.keys
}

/**
 * The only source of ids that may be searched, quoted or shown. Students get what stage order and course rules open to them,
 * staff everything in their course. Media records count only through a content they are linked to, and only if the media module
 * lets the user open them. Nothing here is cached.
 */
@Component
class AccessibleSources(private val contents: ContentApi, private val media: MediaApi) {
    /** [courseIds] null: all courses of the user. Courses without access are left out. */
    fun forUser(user: LoggedInUser, courseIds: Collection<UUID>?): Accessible {
        val contentIds = contentIds(user, courseIds)
        val contentsOfRecord = mutableMapOf<UUID, MutableSet<UUID>>()
        if (contentIds.isNotEmpty()) {
            val records = media.mediaRecordIdsByContentIds(contentIds.toList())
            contentIds.forEach { content -> records[content].orEmpty().forEach { contentsOfRecord.getOrPut(it) { mutableSetOf() } += content } }
        }
        contentsOfRecord.keys.retainAll(media.recordIdsOpenTo(user, contentsOfRecord.keys.toList()))
        return Accessible(contentIds, contentsOfRecord)
    }

    fun courseIds(user: LoggedInUser, courseIds: Collection<UUID>?): List<UUID> =
        (courseIds ?: user.courseMemberships.map { it.courseId }).distinct().filter { user.hasAccessToCourse(it) }

    fun contentIds(user: LoggedInUser, courseIds: Collection<UUID>?): Set<UUID> {
        val (staffed, attended) = courseIds(user, courseIds).partition { user.isStaffOf(it) }
        val all = staffed.flatMap { course -> contents.contentsByCourseId(course).map { it.id } }
        val open = if (attended.isEmpty()) emptyList() else contents.contentIdsAvailableTo(user.id, attended)
        return (all + open).toSet()
    }

    /** For records another module has already returned: those whose processed text the user may read. */
    fun readable(user: LoggedInUser, recordIds: Collection<UUID>): Set<UUID> = media.recordIdsOpenTo(user, recordIds)
}

fun LoggedInUser.isStaffOf(courseId: UUID) = hasAccessToCourse(courseId, UserRoleInCourse.TUTOR)
