package de.unistuttgart.iste.meitrex.course.service

import de.unistuttgart.iste.meitrex.contracts.event.ChapterChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.course.persistence.ChapterRepository
import de.unistuttgart.iste.meitrex.course.persistence.CourseEntity
import de.unistuttgart.iste.meitrex.course.persistence.CourseRepository
import de.unistuttgart.iste.meitrex.course.persistence.MembershipRepository
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CreateCourseInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateCourseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

@Service
@Transactional
class CourseService(
    private val courses: CourseRepository,
    private val chapters: ChapterRepository,
    private val memberships: MembershipRepository,
    private val membershipService: MembershipService,
    private val events: DomainEvents,
) {
    /** [creatorId] becomes administrator of the course. */
    fun create(input: CreateCourseInput, creatorId: UUID): Course {
        requireStartBeforeEnd(input.startDate, input.endDate)
        val course = courses.save(
            CourseEntity(
                title = input.title,
                description = input.description,
                startDate = input.startDate,
                endDate = input.endDate,
                published = input.published,
                startYear = input.startYear,
                yearDivision = input.yearDivision,
            ),
        )
        events.publish(CourseChangeEvent(course.id!!, CrudOperation.CREATE))
        membershipService.add(creatorId, course.id!!, UserRoleInCourse.ADMINISTRATOR)
        return course.toDto()
    }

    fun update(input: UpdateCourseInput): Course {
        requireStartBeforeEnd(input.startDate, input.endDate)
        val course = courses.getOrThrow(input.id).apply {
            title = input.title
            description = input.description
            startDate = input.startDate
            endDate = input.endDate
            published = input.published
            startYear = input.startYear
            yearDivision = input.yearDivision
        }
        events.publish(CourseChangeEvent(input.id, CrudOperation.UPDATE))
        return course.toDto()
    }

    fun delete(id: UUID): UUID {
        courses.getOrThrow(id)
        val chapterIds = chapters.findIdsByCourse(id)
        val members = memberships.findByCourse(id)
        courses.deleteAllByIdInBatch(listOf(id)) // the database removes chapters and memberships with it
        members.forEach { events.publish(UserCourseMembershipChangedEvent(it.id.userId, id, previousRole = it.role, newRole = null)) }
        if (chapterIds.isNotEmpty()) events.publish(ChapterChangeEvent(chapterIds, CrudOperation.DELETE))
        events.publish(CourseChangeEvent(id, CrudOperation.DELETE))
        return id
    }
}

internal fun requireStartBeforeEnd(start: OffsetDateTime, end: OffsetDateTime) {
    if (start.isAfter(end)) throw InvalidInputException("Start date must be before end date")
}
