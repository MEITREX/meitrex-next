package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordProgressData
import de.unistuttgart.iste.meitrex.generated.dto.MediaType
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.LockModeType
import jakarta.persistence.Table
import org.hibernate.annotations.DynamicUpdate
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.io.Serializable
import java.time.OffsetDateTime
import java.util.UUID

/** Updates only what changed: a new file may be taken over while somebody renames the record. */
@Entity
@DynamicUpdate
@Table(schema = "media", name = "media_record")
class MediaRecordEntity(
    var name: String,
    val creatorId: UUID,
    @Enumerated(EnumType.STRING)
    var type: MediaType,
) : WithId<UUID> {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override var id: UUID? = null

    val createdAt: OffsetDateTime = OffsetDateTime.now()

    /** Members of these courses may see the record, but not open it: see [MediaRecordService.openable]. Contains at least the courses of all [contentIds]. */
    @ElementCollection
    @CollectionTable(schema = "media", name = "media_record_course", joinColumns = [JoinColumn(name = "media_record_id")])
    @Column(name = "course_id")
    var courseIds: MutableSet<UUID> = mutableSetOf()

    @ElementCollection
    @CollectionTable(schema = "media", name = "media_record_content", joinColumns = [JoinColumn(name = "media_record_id")])
    @Column(name = "content_id")
    var contentIds: MutableSet<UUID> = mutableSetOf()

    /** The version we last saw in the store; null until the first upload is finished. */
    @Embedded
    var file: StoredFile? = null
        protected set

    /** Whether the store has a PDF made from an Office file. */
    var pdfStored: Boolean = false

    var pageCount: Int? = null
    var durationSeconds: Float? = null

    /** Nobody could reach the record any more. */
    val isLost: Boolean get() = creatorId == DELETED_USER && courseIds.isEmpty()

    /** What we know about the previous version does not hold for the new one. */
    fun replaceFile(newFile: StoredFile?) {
        file = newFile
        pdfStored = false
        pageCount = null
        durationSeconds = null
    }
}

@Embeddable
class StoredFile(
    /** Every version has its own key, to which nobody has an upload address. */
    @Column(name = "file_key")
    val key: String,
    @Column(name = "file_etag")
    val etag: String,
    @Column(name = "file_size")
    val size: Long,
    @Column(name = "file_content_type")
    val contentType: String?,
)

/** Exists once the user has worked on the record. */
@Entity
@Table(schema = "media", name = "media_record_progress")
class MediaRecordProgressEntity(
    @EmbeddedId
    val id: Key,
    val workedOnAt: OffsetDateTime,
) {
    @Embeddable
    data class Key(val mediaRecordId: UUID, val userId: UUID) : Serializable
}

/** Upload and internal addresses are left blank: see [MediaRecordController] for who gets which. */
fun MediaRecordEntity.toDto() = MediaRecord(
    id = id!!,
    courseIds = courseIds.toList(),
    name = name,
    creatorId = creatorId,
    type = type,
    contentIds = contentIds.toList(),
    uploadUrl = "",
    downloadUrl = "",
    standardizedDownloadUrl = null,
    internalUploadUrl = "",
    internalDownloadUrl = "",
    contentType = file?.contentType,
    fileSize = file?.size?.toDouble(),
    pageCount = pageCount,
    durationSeconds = durationSeconds?.toDouble(),
    userProgressData = MediaRecordProgressData(workedOn = false),
)

interface ContentLink {
    val contentId: UUID
    val mediaRecordId: UUID
}

interface MediaRecordRepository : MeitrexRepository<MediaRecordEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MediaRecordEntity m where m.id = :id")
    fun lockById(id: UUID): MediaRecordEntity?

    /** In the order of their ids, so that two calls do not wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MediaRecordEntity m where m.id in :ids order by m.id")
    fun lockAllById(ids: Collection<UUID>): List<MediaRecordEntity>

    @Query("select m.id from MediaRecordEntity m where exists (select 1 from m.courseIds c where c = :courseId)")
    fun findIdsByCourseId(courseId: UUID): List<UUID>

    @Query("select id from media.media_record where creator_id = :creatorId order by id for update", nativeQuery = true)
    fun lockIdsByCreator(creatorId: UUID): List<UUID>

    /** Those that are used in a content or course get another creator. */
    @Modifying
    @Query(
        """update media.media_record m set creator_id = :newCreatorId where creator_id = :creatorId
           and (exists (select 1 from media.media_record_content where media_record_id = m.id)
                or exists (select 1 from media.media_record_course where media_record_id = m.id))""",
        nativeQuery = true,
    )
    fun handOverUsed(creatorId: UUID, newCreatorId: UUID): Int

    fun findAllByCreatorIdInOrderByCreatedAt(creatorIds: Collection<UUID>): List<MediaRecordEntity>

    @Query("select m from MediaRecordEntity m where exists (select 1 from m.contentIds c where c in :contentIds) order by m.createdAt")
    fun findAllByContentIds(contentIds: Collection<UUID>): List<MediaRecordEntity>

    @Query("select m from MediaRecordEntity m where exists (select 1 from m.courseIds c where c in :courseIds) order by m.createdAt")
    fun findAllByCourseIds(courseIds: Collection<UUID>): List<MediaRecordEntity>

    @Query("select c as contentId, m.id as mediaRecordId from MediaRecordEntity m join m.contentIds c where c in :contentIds order by m.createdAt")
    fun findLinksByContentIds(contentIds: Collection<UUID>): List<ContentLink>

    @Query("select c as contentId, m.id as mediaRecordId from MediaRecordEntity m join m.contentIds c where m.id in :ids")
    fun findLinksByMediaRecordIds(ids: Collection<UUID>): List<ContentLink>
}

/** Everything that changes a record locks it before reading it; an upload may be taken over at the same time. */
fun MediaRecordRepository.lockOrThrow(id: UUID): MediaRecordEntity = lockById(id) ?: throw MeitrexNotFoundException("MediaRecord", id)

interface MediaRecordProgressRepository : org.springframework.data.repository.Repository<MediaRecordProgressEntity, MediaRecordProgressEntity.Key> {
    fun findAllByIdUserIdAndIdMediaRecordIdIn(userId: UUID, mediaRecordIds: Collection<UUID>): List<MediaRecordProgressEntity>

    /** 1 if this was the first time, 0 if not, also when two requests arrive at once. */
    @Modifying
    @Query(
        "insert into media.media_record_progress (media_record_id, user_id, worked_on_at) values (:mediaRecordId, :userId, now()) on conflict do nothing",
        nativeQuery = true,
    )
    fun insertIfAbsent(mediaRecordId: UUID, userId: UUID): Int

    @Modifying
    @Query("update media.media_record_progress set worked_on_at = now() where media_record_id = :mediaRecordId and user_id = :userId", nativeQuery = true)
    fun refresh(mediaRecordId: UUID, userId: UUID): Int

    /** 1 if the content was not finished before. */
    @Modifying
    @Query("insert into media.finished_content (content_id, user_id) values (:contentId, :userId) on conflict do nothing", nativeQuery = true)
    fun finishContent(contentId: UUID, userId: UUID): Int

    @Modifying
    @Query("delete from media.finished_content where content_id in (:contentIds)", nativeQuery = true)
    fun forgetContents(contentIds: Collection<UUID>)

    @Modifying
    @Query("delete from media.media_record_progress where user_id = :userId", nativeQuery = true)
    fun forgetUser(userId: UUID)

    /** Not the progress in records that are also in one of [otherCourseIds]. */
    @Modifying
    @Query(
        """delete from media.media_record_progress p where user_id = :userId
           and exists (select 1 from media.media_record_course c where c.media_record_id = p.media_record_id and c.course_id = :courseId)
           and not exists (select 1 from media.media_record_course c where c.media_record_id = p.media_record_id and c.course_id in (:otherCourseIds))""",
        nativeQuery = true,
    )
    fun forgetUserInCourse(userId: UUID, courseId: UUID, otherCourseIds: Collection<UUID>)

    @Modifying
    @Query("delete from media.finished_content where user_id = :userId", nativeQuery = true)
    fun forgetFinished(userId: UUID)

    @Modifying
    @Query("delete from media.finished_content where user_id = :userId and content_id in (:contentIds)", nativeQuery = true)
    fun forgetFinished(userId: UUID, contentIds: Collection<UUID>)
}
