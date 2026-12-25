package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaContentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaRecordInput
import de.unistuttgart.iste.meitrex.generated.dto.DocumentRecordSegment
import de.unistuttgart.iste.meitrex.generated.dto.DocumentSource
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UpdateMediaRecordInput
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.generated.dto.VideoRecordSegment
import de.unistuttgart.iste.meitrex.generated.dto.VideoSource
import de.unistuttgart.iste.meitrex.media.upload.UploadKind
import de.unistuttgart.iste.meitrex.media.upload.Uploads
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourses
import de.unistuttgart.iste.meitrex.platform.security.requireGlobalPermission
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import java.util.UUID

@Controller
class MediaRecordController(private val records: MediaRecordService, private val files: MediaFiles, private val uploads: Uploads) {
    @QueryMapping
    fun mediaRecordsByIds(@Argument ids: List<UUID>, @ContextValue currentUser: LoggedInUser): List<MediaRecord> =
        records.byIds(ids).onEach { currentUser.requireView(it) }

    @QueryMapping
    fun findMediaRecordsByIds(@Argument ids: List<UUID>, @ContextValue currentUser: LoggedInUser): List<MediaRecord?> =
        records.find(ids).map { record -> record?.takeIf { currentUser.mayView(it) } }

    @QueryMapping
    fun mediaRecords(@ContextValue currentUser: LoggedInUser): List<MediaRecord> {
        currentUser.requireGlobalPermission()
        return records.all()
    }

    @QueryMapping
    fun userMediaRecords(@ContextValue currentUser: LoggedInUser): List<MediaRecord> = records.byCreators(listOf(currentUser.id)).single()

    @QueryMapping
    fun mediaRecordsForUsers(@Argument userIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> {
        if (userIds.any { it != currentUser.id }) currentUser.requireGlobalPermission()
        return records.byCreators(userIds)
    }

    @QueryMapping
    fun mediaRecordsByContentIds(@Argument contentIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> =
        records.byContents(contentIds).onEach { group -> group.forEach { currentUser.requireView(it) } }

    @QueryMapping
    fun mediaRecordsForCourses(@Argument courseIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> {
        currentUser.requireAccessToCourses(courseIds)
        return records.listedInCourses(courseIds, currentUser)
    }

    @MutationMapping
    fun createMediaRecord(@Argument input: CreateMediaRecordInput, @ContextValue currentUser: LoggedInUser) = records.create(input, currentUser)

    @MutationMapping
    fun updateMediaRecord(@Argument input: UpdateMediaRecordInput, @ContextValue currentUser: LoggedInUser) = records.update(input, currentUser)

    @MutationMapping
    fun deleteMediaRecord(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = records.delete(id, currentUser)

    /** The size is part of the signature, so the store refuses anything larger than what was checked here. */
    @MutationMapping
    fun createMediaRecordUpload(@Argument id: UUID, @Argument fileSize: Double, @ContextValue currentUser: LoggedInUser): String {
        val record = records.byIds(listOf(id)).single()
        currentUser.requireManage(record)
        return files.uploadUrl(record, fileSize.toLong())
    }

    @MutationMapping
    fun confirmMediaRecordUpload(@Argument id: UUID, @ContextValue currentUser: LoggedInUser): MediaRecord {
        currentUser.requireManage(records.byIds(listOf(id)).single())
        uploads.confirm(UploadKind.MEDIA_RECORD, id)
        return records.byIds(listOf(id)).single()
    }

    @MutationMapping
    fun setLinkedMediaRecordsForContent(
        @Argument contentId: UUID,
        @Argument mediaRecordIds: List<UUID>,
        @ContextValue currentUser: LoggedInUser,
    ): List<MediaRecord> = records.setLinkedRecords(contentId, mediaRecordIds, currentUser)

    @MutationMapping
    fun setMediaRecordsForCourse(
        @Argument courseId: UUID,
        @Argument mediaRecordIds: List<UUID>,
        @ContextValue currentUser: LoggedInUser,
    ): List<MediaRecord> = records.addToCourse(courseId, mediaRecordIds, currentUser)

    @MutationMapping
    fun removeMediaRecordsFromCourse(
        @Argument courseId: UUID,
        @Argument mediaRecordIds: List<UUID>,
        @ContextValue currentUser: LoggedInUser,
    ): List<UUID> = records.removeFromCourse(courseId, mediaRecordIds, currentUser)

    @MutationMapping
    fun createMediaContentAndLinkRecords(
        @Argument contentInput: CreateMediaContentInput,
        @Argument mediaRecordIds: List<UUID>,
        @ContextValue currentUser: LoggedInUser,
    ): MediaContent = records.createMediaContentAndLink(contentInput, mediaRecordIds, currentUser)

    @MutationMapping
    fun logMediaRecordWorkedOn(@Argument mediaRecordId: UUID, @ContextValue currentUser: LoggedInUser): MediaRecord =
        records.logWorkedOn(mediaRecordId, currentUser)

    // The parent may come from another module, so its fields check access again.

    /** Blank until a file has been uploaded, and for students unless a content with it is available. */
    @BatchMapping(typeName = "MediaRecord", field = "downloadUrl")
    fun downloadUrl(mediaRecords: List<MediaRecord>, @ContextValue currentUser: LoggedInUser): List<String> {
        val urls = files.downloadUrls(records.openable(mediaRecords, currentUser))
        return mediaRecords.map { urls[it.id].orEmpty() }
    }

    @BatchMapping(typeName = "MediaRecord", field = "attachmentUrl")
    fun attachmentUrl(mediaRecords: List<MediaRecord>, @ContextValue currentUser: LoggedInUser): Map<MediaRecord, String> {
        val urls = files.attachmentUrls(records.openable(mediaRecords, currentUser))
        return mediaRecords.withValues { urls[it.id] }
    }

    @BatchMapping(typeName = "MediaRecord", field = "standardizedDownloadUrl")
    fun standardizedDownloadUrl(mediaRecords: List<MediaRecord>, @ContextValue currentUser: LoggedInUser): Map<MediaRecord, String> {
        val urls = files.pdfUrls(records.openable(mediaRecords, currentUser))
        return mediaRecords.withValues { urls[it.id] }
    }

    @BatchMapping(typeName = "MediaRecord", field = "userProgressData")
    fun userProgressData(mediaRecords: List<MediaRecord>, @ContextValue currentUser: LoggedInUser): List<MediaRecordProgressData> =
        records.progressOf(currentUser.id, mediaRecords.map { it.id })

    @BatchMapping(typeName = "MediaContent", field = "mediaRecords")
    fun recordsOfContents(contents: List<MediaContent>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> =
        records.byContents(contents.map { it.id }).map { group -> group.filter { currentUser.mayView(it) } }

    @BatchMapping(typeName = "Course", field = "mediaRecords")
    fun recordsOfCourses(courses: List<Course>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> {
        val accessible = courses.map { it.id }.filter { currentUser.hasAccessToCourse(it) }
        val byCourse = accessible.zip(records.listedInCourses(accessible, currentUser)).toMap()
        return courses.map { byCourse[it.id].orEmpty() }
    }

    /** Empty for other users, unless a super user asks. */
    @BatchMapping(typeName = "UserInfo", field = "mediaRecords")
    fun recordsOfUsers(users: List<UserInfo>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> {
        val visible = users.map { it.id }.filter { currentUser.isSuperUser || it == currentUser.id }
        val byUser = visible.zip(records.byCreators(visible)).toMap()
        return users.map { byUser[it.id].orEmpty() }
    }

    @BatchMapping(typeName = "DocumentRecordSegment", field = "mediaRecord")
    fun recordsOfPages(segments: List<DocumentRecordSegment>, @ContextValue currentUser: LoggedInUser): Map<DocumentRecordSegment, MediaRecord> {
        val byId = visibleById(segments.map { it.mediaRecordId }, currentUser)
        return segments.withValues { byId[it.mediaRecordId] }
    }

    @BatchMapping(typeName = "VideoRecordSegment", field = "mediaRecord")
    fun recordsOfVideoSegments(segments: List<VideoRecordSegment>, @ContextValue currentUser: LoggedInUser): Map<VideoRecordSegment, MediaRecord> {
        val byId = visibleById(segments.map { it.mediaRecordId }, currentUser)
        return segments.withValues { byId[it.mediaRecordId] }
    }

    @BatchMapping(typeName = "DocumentSource", field = "mediaRecords")
    fun recordsOfDocumentSources(sources: List<DocumentSource>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> =
        findMediaRecordsByIds(sources.map { it.mediaRecordId }, currentUser).map(::listOfNotNull)

    @BatchMapping(typeName = "VideoSource", field = "mediaRecords")
    fun recordsOfVideoSources(sources: List<VideoSource>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecord>> =
        findMediaRecordsByIds(sources.map { it.mediaRecordId }, currentUser).map(::listOfNotNull)

    private fun visibleById(ids: List<UUID>, currentUser: LoggedInUser) =
        findMediaRecordsByIds(ids, currentUser).filterNotNull().associateBy { it.id }

    /** A batch mapping cannot return a list with nulls; what is missing in a map becomes null. */
    private fun <K, V : Any> List<K>.withValues(value: (K) -> V?): Map<K, V> =
        mapNotNull { key -> value(key)?.let { key to it } }.toMap()
}
