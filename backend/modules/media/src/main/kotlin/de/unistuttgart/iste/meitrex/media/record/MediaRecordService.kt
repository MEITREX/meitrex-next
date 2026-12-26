package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentMediaRecordLinksSetEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordWorkedOnEvent
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaContentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaRecordInput
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UpdateMediaRecordInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.isPerson
import de.unistuttgart.iste.meitrex.media.upload.cleanFileName
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.error.MissingGlobalPermissionsException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.findAllInOrder
import de.unistuttgart.iste.meitrex.platform.persistence.getAllInOrder
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourses
import java.util.UUID
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Functions that take the current user check what the user may do; the others leave it to the caller. */
@Service
@Transactional
class MediaRecordService(
    private val records: MediaRecordRepository,
    private val progress: MediaRecordProgressRepository,
    private val files: MediaFiles,
    private val embedded: EmbeddedFiles,
    private val notices: MaterialNotices,
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val events: DomainEvents,
) {
    @Transactional(readOnly = true)
    fun all(): List<MediaRecord> = records.findAll().map { it.toDto() }

    @Transactional(readOnly = true)
    fun byIds(ids: List<UUID>): List<MediaRecord> = records.getAllInOrder(ids).map { it.toDto() }

    @Transactional(readOnly = true)
    fun find(ids: List<UUID>): List<MediaRecord?> = records.findAllInOrder(ids).map { it?.toDto() }

    @Transactional(readOnly = true)
    fun byCreators(userIds: List<UUID>): List<List<MediaRecord>> {
        val byCreator = records.findAllByCreatorIdInOrderByCreatedAt(userIds.toSet() - DELETED_USER).map { it.toDto() }.groupBy { it.creatorId }
        return userIds.map { byCreator[it].orEmpty() }
    }

    @Transactional(readOnly = true)
    fun byContents(contentIds: List<UUID>): List<List<MediaRecord>> {
        val found = records.findAllByContentIds(contentIds.toSet()).map { it.toDto() }
        return contentIds.map { id -> found.filter { id in it.contentIds } }
    }

    @Transactional(readOnly = true)
    fun byCourses(courseIds: List<UUID>): List<List<MediaRecord>> {
        val found = records.findAllByCourseIds(courseIds.toSet()).map { it.toDto() }
        return courseIds.map { id -> found.filter { id in it.courseIds } }
    }

    fun create(input: CreateMediaRecordInput, user: LoggedInUser): MediaRecord {
        val mayUpload = user.isSuperUser || LoggedInUser.RealmRole.COURSE_CREATOR in user.realmRoles ||
            user.courseMemberships.any { it.role == UserRoleInCourse.ADMINISTRATOR }
        if (!mayUpload) throw MissingGlobalPermissionsException()
        // written at once, because the notices refer to it without Hibernate
        val record = records.saveAndFlush(MediaRecordEntity(cleanFileName(input.name), user.id, input.type))
        files.expectUpload(record.id!!)
        changeLinks(record, input.contentIds.toSet(), user)
        return record.toDto()
    }

    fun update(input: UpdateMediaRecordInput, user: LoggedInUser): MediaRecord {
        val record = records.lockOrThrow(input.id)
        user.requireManage(record.toDto())
        record.name = cleanFileName(input.name)
        record.type = input.type
        changeLinks(record, input.contentIds.toSet(), user)
        return record.toDto()
    }

    private fun changeLinks(record: MediaRecordEntity, contentIds: Set<UUID>, user: LoggedInUser) {
        val added = contentIds - record.contentIds
        val changed = added + (record.contentIds - contentIds)
        if (changed.isEmpty()) return
        val courseByContent = contents.contentsByIds(added.toList()).associate { it.id to it.metadata.courseId }
        (added - courseByContent.keys).firstOrNull()?.let { throw MeitrexNotFoundException("Content", it) }
        user.requireAccessToCourses(courseByContent.values, UserRoleInCourse.ADMINISTRATOR)
        record.contentIds.retainAll(contentIds)
        record.contentIds += added
        record.courseIds += courseByContent.values
        courseByContent.values.toSet().forEach { notices.expect(record.id!!, it) }
        val links = records.findLinksByContentIds(changed).groupBy({ it.contentId }, { it.mediaRecordId })
        changed.forEach { events.publish(ContentMediaRecordLinksSetEvent(it, links[it].orEmpty())) }
    }

    fun delete(id: UUID, user: LoggedInUser): UUID {
        val record = records.lockOrThrow(id)
        user.requireManage(record.toDto())
        files.delete(record)
        return id
    }

    fun setLinkedRecords(contentId: UUID, recordIds: List<UUID>, user: LoggedInUser): List<MediaRecord> {
        val courseId = contents.courseIdOfContent(contentId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        return setLinkedRecords(contentId, courseId, recordIds, user)
    }

    fun createMediaContentAndLink(input: CreateMediaContentInput, recordIds: List<UUID>, user: LoggedInUser): MediaContent {
        if (input.metadata.type != ContentType.MEDIA) throw InvalidInputException("A media content must have the type MEDIA.")
        val courseId = courses.courseIdOfChapter(input.metadata.chapterId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        val content = contents.createMediaContent(courseId, input)
        setLinkedRecords(content.id, courseId, recordIds, user)
        return content
    }

    private fun setLinkedRecords(contentId: UUID, courseId: UUID, recordIds: List<UUID>, user: LoggedInUser): List<MediaRecord> {
        val ids = recordIds.distinct()
        val before = records.findLinksByContentIds(listOf(contentId)).map { it.mediaRecordId }
        val locked = records.lockAllById((ids + before).toSet()).associateBy { it.id!! }
        val linked = ids.map { locked[it] ?: throw MeitrexNotFoundException("MediaRecord", it) }
        // otherwise one could make the file of another course visible in one's own
        linked.filter { contentId !in it.contentIds }.forEach { user.requireShare(it.toDto()) }
        (locked - ids.toSet()).values.forEach { it.contentIds.remove(contentId) }
        linked.forEach {
            if (it.contentIds.add(contentId)) notices.expect(it.id!!, courseId)
            it.courseIds.add(courseId)
        }
        events.publish(ContentMediaRecordLinksSetEvent(contentId, ids))
        return linked.map { it.toDto() }
    }

    /** Only adds: records of the course that are not in [recordIds] stay. Students see nothing of them before a content shows them. */
    fun addToCourse(courseId: UUID, recordIds: List<UUID>, user: LoggedInUser): List<MediaRecord> {
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        val locked = records.lockAllById(recordIds.toSet()).associateBy { it.id }
        val added = recordIds.distinct().map { locked[it] ?: throw MeitrexNotFoundException("MediaRecord", it) }
        added.filter { courseId !in it.courseIds }.forEach {
            user.requireShare(it.toDto())
            it.courseIds.add(courseId)
        }
        return added.map { it.toDto() }
    }

    /** Also takes the records out of the contents of the course. Other courses keep them, and so does their creator. */
    fun removeFromCourse(courseId: UUID, recordIds: List<UUID>, user: LoggedInUser): List<UUID> {
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        val removed = records.lockAllById(recordIds.toSet()).filter { courseId in it.courseIds }
        val linked = removed.flatMap { it.contentIds }.distinct()
        val ofCourse = contents.contentsByIds(linked).filter { it.metadata.courseId == courseId }.map { it.id }.toSet()
        removed.forEach {
            it.contentIds -= ofCourse
            it.courseIds -= courseId
            notices.forget(it.id!!, courseId)
            if (it.isLost) files.delete(it)
        }
        val left = records.findLinksByContentIds(ofCourse).groupBy({ it.contentId }, { it.mediaRecordId })
        ofCourse.forEach { events.publish(ContentMediaRecordLinksSetEvent(it, left[it].orEmpty())) }
        return recordIds
    }

    /** Records of each course as its members find them in a list: students only those they can open there. */
    @Transactional(readOnly = true)
    fun listedInCourses(courseIds: List<UUID>, user: LoggedInUser): List<List<MediaRecord>> {
        val found = byCourses(courseIds)
        val (staffed, attended) = courseIds.zip(found).partition { (course) -> user.hasAccessToCourse(course, UserRoleInCourse.TUTOR) }
        if (attended.isEmpty()) return found
        // the name of a picture embedded in a hint may be the solution, so such files are not listed
        val open = openable(attended.flatMap { it.second }.distinct(), user, orEmbedded = false).toSet()
        val courses = staffed.map { it.first }.toSet()
        return courseIds.zip(found).map { (course, records) -> if (course in courses) records else records.filter { it.id in open } }
    }

    /**
     * Ids of those records whose file the user may open. Students need an available content in a course of the record that
     * shows the file: a media content with the record, or an assessment with the record in one of its texts. A record that
     * is only in the course is still being prepared, or has been taken out of its contents.
     */
    @Transactional(readOnly = true)
    fun openable(candidates: List<MediaRecord>, user: LoggedInUser, orEmbedded: Boolean = true): List<UUID> {
        val (free, restricted) = candidates.filter { user.mayView(it) }.partition { record ->
            user.isSuperUser || user.isPerson(record.creatorId) || record.courseIds.any { user.hasAccessToCourse(it, UserRoleInCourse.TUTOR) }
        }
        if (restricted.isEmpty()) return free.map { it.id }
        val attended = restricted.flatMap { it.courseIds }.distinct().filter { user.hasAccessToCourse(it) }
        val available = contents.contentIdsAvailableTo(user.id, attended).toSet()
        val (linked, others) = restricted.partition { record -> record.contentIds.any { it in available } }
        val shown = if (orEmbedded) shownInTexts(others, available) else emptyList()
        return (free + linked + shown).map { it.id }
    }

    /**
     * Unlike a link, a text can name any record. So the course counts too: otherwise an administrator of one course could open
     * the files of another by embedding them.
     */
    private fun shownInTexts(records: List<MediaRecord>, available: Set<UUID>): List<MediaRecord> {
        val shownIn = embedded.contentsShowing(records.map { it.id }).mapValues { (_, contentIds) -> contentIds.filter { it in available } }
        val found = shownIn.values.flatten().distinct().ifEmpty { return emptyList() }
        val courseOf = contents.contentsByIds(found).associate { it.id to it.metadata.courseId }
        return records.filter { record -> shownIn[record.id].orEmpty().any { courseOf[it] in record.courseIds } }
    }

    fun logWorkedOn(id: UUID, user: LoggedInUser): MediaRecord {
        val record = records.getOrThrow(id).toDto()
        user.requireView(record)
        // a picture in a question is not material: working on the quiz is what counts
        if (openable(listOf(record), user, orEmbedded = false).isEmpty()) throw InvalidInputException("This file is not open yet.", "NOT_AVAILABLE")
        val first = progress.insertIfAbsent(id, user.id) == 1
        if (!first) progress.refresh(id, user.id)
        events.publish(MediaRecordWorkedOnEvent(user.id, id, wasAlreadyWorkedOn = !first))
        finishContents(record.contentIds, user)
        return record
    }

    /** Not only at the first time: the record may have been linked to a content since then, or the content has become available. */
    private fun finishContents(contentIds: List<UUID>, user: LoggedInUser) {
        val completed = completedContents(contentIds, user.id)
        if (completed.isEmpty()) return
        contents.contentsByIds(completed)
            .filter { user.mayWorkOn(it.id, it.metadata.courseId) && progress.finishContent(it.id, user.id) == 1 }
            .forEach { events.publish(ContentProgressedEvent(user.id, it.id, success = true, correctness = 1.0)) }
    }

    private fun LoggedInUser.mayWorkOn(contentId: UUID, courseId: UUID) = hasAccessToCourse(courseId, UserRoleInCourse.TUTOR) ||
        hasAccessToCourse(courseId) && contents.isAvailableToBeWorkedOn(contentId, id)

    /** Those of [contentIds] of which the user has worked on every record. */
    private fun completedContents(contentIds: List<UUID>, userId: UUID): List<UUID> {
        if (contentIds.isEmpty()) return emptyList()
        val links = records.findLinksByContentIds(contentIds)
        val done = progress.findAllByIdUserIdAndIdMediaRecordIdIn(userId, links.map { it.mediaRecordId }.toSet()).map { it.id.mediaRecordId }.toSet()
        return links.groupBy({ it.contentId }, { it.mediaRecordId }).filterValues { done.containsAll(it) }.keys.toList()
    }

    @Transactional(readOnly = true)
    fun progressOf(userId: UUID, recordIds: List<UUID>): List<MediaRecordProgressData> {
        val byRecord = progress.findAllByIdUserIdAndIdMediaRecordIdIn(userId, recordIds.toSet()).associateBy { it.id.mediaRecordId }
        return recordIds.map { MediaRecordProgressData(workedOn = it in byRecord, dateWorkedOn = byRecord[it]?.workedOnAt) }
    }
}
