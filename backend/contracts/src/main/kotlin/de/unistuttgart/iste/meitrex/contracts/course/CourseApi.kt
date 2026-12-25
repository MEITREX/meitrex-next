package de.unistuttgart.iste.meitrex.contracts.course

import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import java.util.UUID

/**
 * Implemented by the course module. No call checks permissions: that is up to the caller. The fields `chapters`,
 * `memberships` and `numberOfCourseMemberships` of the returned courses are empty: only GraphQL resolves them.
 */
interface CourseApi {
    /** Throws if the course does not exist. */
    fun courseById(id: UUID): Course

    /** Result has the order of [ids]; throws if one is missing. */
    fun coursesByIds(ids: List<UUID>): List<Course>

    fun chaptersByCourseId(courseId: UUID): List<Chapter>

    /** Result has the order of [ids]; throws if one is missing. */
    fun chaptersByIds(ids: List<UUID>): List<Chapter>

    fun courseIdOfChapter(chapterId: UUID): UUID

    /** [available] true or false restricts to courses that are or are not open to the user now; null returns all. */
    fun membershipsOfUser(userId: UUID, available: Boolean? = null): List<CourseMembership>

    fun membershipsInCourse(courseId: UUID): List<CourseMembership>

    /**
     * Members whom an administrator has added and who have not opened the course since, with what the administrator typed
     * to find them. Whoever teaches the course must not learn more about them than that: nobody has asked them.
     */
    fun notYetOpenedBy(courseId: UUID): Map<UUID, String>

    /** Those of [userIds] that are a member of at least one of [courseIds], in any role. */
    fun membersAmong(userIds: Collection<UUID>, courseIds: Collection<UUID>): Set<UUID>
}
