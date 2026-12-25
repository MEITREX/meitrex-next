package de.unistuttgart.iste.meitrex.course.service

import de.unistuttgart.iste.meitrex.contracts.event.ChapterChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.course.persistence.ChapterEntity
import de.unistuttgart.iste.meitrex.course.persistence.ChapterRepository
import de.unistuttgart.iste.meitrex.course.persistence.CourseRepository
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.CreateChapterInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateChapterInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

@Service
@Transactional
class ChapterService(
    private val chapters: ChapterRepository,
    private val courses: CourseRepository,
    private val events: DomainEvents,
) {
    fun create(input: CreateChapterInput): Chapter {
        requireValidDates(input.startDate, input.endDate, input.suggestedStartDate, input.suggestedEndDate)
        val chapter = chapters.save(
            ChapterEntity(
                course = courses.getOrThrow(input.courseId),
                title = input.title,
                description = input.description,
                number = input.number,
                startDate = input.startDate,
                endDate = input.endDate,
                suggestedStartDate = input.suggestedStartDate,
                suggestedEndDate = input.suggestedEndDate,
                startAnnounced = input.startDate.isPast(),
            ),
        )
        events.publish(ChapterChangeEvent(listOf(chapter.id!!), CrudOperation.CREATE))
        return chapter.toDto()
    }

    fun update(input: UpdateChapterInput): Chapter {
        requireValidDates(input.startDate, input.endDate, input.suggestedStartDate, input.suggestedEndDate)
        val chapter = (chapters.findForUpdate(input.id) ?: throw MeitrexNotFoundException("Chapter", input.id)).apply {
            if (!startDate.isEqual(input.startDate)) startAnnounced = input.startDate.isPast()
            title = input.title
            description = input.description
            number = input.number
            startDate = input.startDate
            endDate = input.endDate
            suggestedStartDate = input.suggestedStartDate
            suggestedEndDate = input.suggestedEndDate
        }
        events.publish(ChapterChangeEvent(listOf(input.id), CrudOperation.UPDATE))
        return chapter.toDto()
    }

    fun delete(id: UUID): UUID {
        chapters.delete(chapters.getOrThrow(id))
        events.publish(ChapterChangeEvent(listOf(id), CrudOperation.DELETE))
        return id
    }

    private fun OffsetDateTime.isPast() = !isAfter(OffsetDateTime.now())
}

internal fun requireValidDates(
    start: OffsetDateTime,
    end: OffsetDateTime,
    suggestedStart: OffsetDateTime?,
    suggestedEnd: OffsetDateTime?,
) {
    requireStartBeforeEnd(start, end)
    fun check(valid: Boolean, message: String) {
        if (!valid) throw InvalidInputException(message)
    }
    if (suggestedStart != null) {
        check(!suggestedStart.isBefore(start), "Suggested start date must be after start date")
        check(!suggestedStart.isAfter(end), "Suggested start date must be before end date")
    }
    if (suggestedEnd != null) {
        check(!suggestedEnd.isBefore(start), "Suggested end date must be after start date")
        check(!suggestedEnd.isAfter(end), "Suggested end date must be before end date")
        check(suggestedStart == null || !suggestedStart.isAfter(suggestedEnd), "Suggested start date must be before suggested end date")
    }
}
