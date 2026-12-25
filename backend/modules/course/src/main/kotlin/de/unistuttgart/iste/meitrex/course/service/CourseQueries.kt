package de.unistuttgart.iste.meitrex.course.service

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.course.persistence.COURSE_SORT_FIELDS
import de.unistuttgart.iste.meitrex.course.persistence.ChapterEntity
import de.unistuttgart.iste.meitrex.course.persistence.ChapterRepository
import de.unistuttgart.iste.meitrex.course.persistence.CourseEntity
import de.unistuttgart.iste.meitrex.course.persistence.CourseRepository
import de.unistuttgart.iste.meitrex.course.persistence.MembershipRepository
import de.unistuttgart.iste.meitrex.course.persistence.chaptersOf
import de.unistuttgart.iste.meitrex.course.persistence.checkedSort
import de.unistuttgart.iste.meitrex.course.persistence.publishedOrIn
import de.unistuttgart.iste.meitrex.course.persistence.toSpecification
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.ChapterFilter
import de.unistuttgart.iste.meitrex.generated.dto.ChapterPayload
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseFilter
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.CoursePayload
import de.unistuttgart.iste.meitrex.generated.dto.Pagination
import de.unistuttgart.iste.meitrex.generated.dto.PaginationInfo
import de.unistuttgart.iste.meitrex.generated.dto.SortDirection
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.persistence.getAllInOrder
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.util.toPageable
import de.unistuttgart.iste.meitrex.platform.util.toPaginationInfo
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

/** One use of `Course.chapters`; equal ones within a GraphQL request are loaded once. */
data class ChapterRequest(val course: Course, val filter: ChapterFilter?, val sort: Sort, val pagination: Pagination?)

/** Everything that only reads. A caller may catch "not found" and go on with its own transaction. */
@Service
@Transactional(readOnly = true, noRollbackFor = [MeitrexNotFoundException::class])
class CourseQueries(
    private val courses: CourseRepository,
    private val chapters: ChapterRepository,
    private val memberships: MembershipRepository,
) : CourseApi {
    override fun courseById(id: UUID): Course = courses.getOrThrow(id).toDto()

    override fun coursesByIds(ids: List<UUID>): List<Course> = courses.getAllInOrder(ids).map { it.toDto() }

    override fun chaptersByCourseId(courseId: UUID): List<Chapter> {
        val found = chapters.findByCourse(courseId)
        val course = found.firstOrNull()?.course?.toDto() ?: return emptyList()
        return found.map { it.toDto(course) }
    }

    override fun chaptersByIds(ids: List<UUID>): List<Chapter> = chapters.getAllInOrder(ids).map { it.toDto() }

    override fun courseIdOfChapter(chapterId: UUID): UUID =
        chapters.findCourseId(chapterId) ?: throw MeitrexNotFoundException("Chapter", chapterId)

    override fun membershipsOfUser(userId: UUID, available: Boolean?): List<CourseMembership> =
        membershipsOfUsers(listOf(userId), available)

    fun membershipsOfUsers(userIds: Collection<UUID>, available: Boolean? = null): List<CourseMembership> {
        val now = OffsetDateTime.now()
        return memberships.findByUsers(userIds)
            .filter { available == null || it.course.isOpen(now) == available }
            .map { it.toDto() }
    }

    override fun membershipsInCourse(courseId: UUID): List<CourseMembership> {
        val found = memberships.findByCourse(courseId)
        val course = found.firstOrNull()?.course?.toDto() ?: return emptyList()
        return found.map { it.toDto(course) }
    }

    override fun membersAmong(userIds: Collection<UUID>, courseIds: Collection<UUID>): Set<UUID> =
        if (userIds.isEmpty() || courseIds.isEmpty()) emptySet() else memberships.findMembersAmong(userIds, courseIds)

    override fun notYetOpenedBy(courseId: UUID): Map<UUID, String> =
        memberships.findNotYetOpened(courseId).associate { it.id.userId to it.addedAs!! }

    fun memberCounts(courseIds: Collection<UUID>): Map<UUID, Int> =
        memberships.countByCourses(courseIds).associate { it.courseId to it.members.toInt() }

    /** Courses that are not published are listed for their members and for super users only. */
    fun findCourses(
        filter: CourseFilter?,
        sortBy: List<String>?,
        sortDirection: List<SortDirection>?,
        pagination: Pagination?,
        user: LoggedInUser,
    ): CoursePayload {
        val sort = checkedSort(COURSE_SORT_FIELDS, "title", sortBy, sortDirection)
        val visible = if (user.isSuperUser) null else publishedOrIn(user.courseMemberships.map { it.courseId })
        val page = courses.findAll(Specification.allOf(listOfNotNull(visible, filter?.toSpecification())), pagination.toPageable(sort))
        return CoursePayload(page.content.map { it.toDto() }, page.toPaginationInfo())
    }

    /** Requests that differ in the course only share one statement, unless they are paginated. */
    fun findChapters(requests: Collection<ChapterRequest>): Map<ChapterRequest, ChapterPayload> {
        val (all, paginated) = requests.partition { it.pagination == null }
        return paginated.associateWith { request ->
            val page = chapters.findAll(request.specification(listOf(request.course.id)), request.pagination.toPageable(request.sort))
            ChapterPayload(page.content.map { it.toDto(request.course) }, page.toPaginationInfo())
        } + all.groupBy { it.filter to it.sort }.values.flatMap { similar ->
            val specification = similar.first().specification(similar.map { it.course.id })
            val byCourse = chapters.findAll(specification, Pageable.unpaged(similar.first().sort)).groupBy { it.course.id }
            similar.map { request ->
                val elements = byCourse[request.course.id].orEmpty().map { it.toDto(request.course) }
                request to ChapterPayload(elements, PaginationInfo(0, elements.size, elements.size, totalPages = 1, hasNext = false))
            }
        }
    }

    private fun ChapterRequest.specification(courseIds: Collection<UUID>): Specification<ChapterEntity> =
        Specification.allOf(listOfNotNull(chaptersOf(courseIds), filter?.toSpecification()))

    /** Without those that do not exist. */
    fun existingCourses(ids: Collection<UUID>): Map<UUID, Course> = courses.findAllById(ids).associate { it.id!! to it.toDto() }

    /** Without those that do not exist. */
    fun existingChapters(ids: Collection<UUID>): Map<UUID, Chapter> = chapters.findAllById(ids).associate { it.id!! to it.toDto() }

    private fun CourseEntity.isOpen(now: OffsetDateTime) = published && startDate.isBefore(now) && endDate.isAfter(now)
}
