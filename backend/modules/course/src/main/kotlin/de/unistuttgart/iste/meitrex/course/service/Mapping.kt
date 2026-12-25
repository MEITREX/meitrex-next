package de.unistuttgart.iste.meitrex.course.service

import de.unistuttgart.iste.meitrex.course.persistence.ChapterEntity
import de.unistuttgart.iste.meitrex.course.persistence.CourseEntity
import de.unistuttgart.iste.meitrex.course.persistence.MembershipEntity
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.ChapterPayload
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.PaginationInfo
import java.util.UUID

/** GraphQL resolves these fields on request; see CourseController and ChapterController. */
private val NO_CHAPTERS = ChapterPayload(emptyList(), PaginationInfo(page = 0, size = 0, totalElements = 0, totalPages = 0, hasNext = false))

fun CourseEntity.toDto() = Course(
    id = id!!,
    title = title,
    description = description,
    startDate = startDate,
    endDate = endDate,
    published = published,
    startYear = startYear,
    yearDivision = yearDivision,
    numberOfCourseMemberships = 0,
    chapters = NO_CHAPTERS,
    memberships = emptyList(),
)

fun ChapterEntity.toDto(course: Course = this.course.toDto()) = Chapter(
    id = id!!,
    title = title,
    description = description,
    number = number,
    startDate = startDate,
    endDate = endDate,
    suggestedStartDate = suggestedStartDate,
    suggestedEndDate = suggestedEndDate,
    course = course,
)

/** For the moment between the deletion of a chapter and that of its contents, which cannot be shown without a chapter. */
fun deletedChapter(id: UUID, course: Course) = Chapter(
    id = id,
    title = "Deleted chapter",
    description = "",
    number = 0,
    startDate = course.startDate,
    endDate = course.endDate,
    course = course,
)

fun MembershipEntity.toDto(course: Course = this.course.toDto()) =
    CourseMembership(userId = id.userId, courseId = id.courseId, role = role, course = course)
