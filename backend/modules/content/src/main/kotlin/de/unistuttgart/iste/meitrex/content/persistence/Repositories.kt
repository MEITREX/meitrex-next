package de.unistuttgart.iste.meitrex.content.persistence

import de.unistuttgart.iste.meitrex.content.service.ContentState
import de.unistuttgart.iste.meitrex.content.service.StagePosition
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import java.time.OffsetDateTime
import java.util.UUID

private const val PACKAGE = "de.unistuttgart.iste.meitrex.content"

private const val SELECT_STATE =
    "select new $PACKAGE.service.ContentState(c.id, c.chapterId, c.courseId, c.stage.id, c.requiredInStage, " +
        "case when p.lastLearnedAt is null then false else true end) " +
        "from ContentEntity c left join ProgressEntity p on p.id.contentId = c.id and p.id.userId = :userId"

interface ContentRepository : MeitrexRepository<ContentEntity, UUID> {
    @Query("select c from ContentEntity c where c.courseId in :courseIds order by c.suggestedDate, c.name, c.id")
    fun findByCourses(courseIds: Collection<UUID>): List<ContentEntity>

    @Query("select c from ContentEntity c where c.chapterId in :chapterIds order by c.suggestedDate, c.name, c.id")
    fun findByChapters(chapterIds: Collection<UUID>): List<ContentEntity>

    /** For changes: the fields of one mutation may run in parallel, so changes to one content must queue up. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ContentEntity c where c.id = :id")
    fun findLocked(id: UUID): ContentEntity?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ContentEntity c where c.chapterId = :chapterId order by c.id")
    fun findLockedByChapter(chapterId: UUID): List<ContentEntity>

    @Query("select c.courseId from ContentEntity c where c.id = :id")
    fun courseIdOf(id: UUID): UUID?

    @Query("$SELECT_STATE where c.courseId in :courseIds")
    fun statesByCourses(userId: UUID, courseIds: Collection<UUID>): List<ContentState>

    @Query("$SELECT_STATE where c.chapterId = :chapterId")
    fun statesByChapter(userId: UUID, chapterId: UUID): List<ContentState>

    @Query(
        """select new $PACKAGE.persistence.ProgressRow(c.id, c.courseId, c.initialLearningInterval, p.learningInterval, p.lastLearnedAt)
           from ContentEntity c left join ProgressEntity p on p.id.contentId = c.id and p.id.userId = :userId
           where c.id in :contentIds""",
    )
    fun progressOf(userId: UUID, contentIds: Collection<UUID>): List<ProgressRow>
}

/** Progress of several users on a course; contents they have not worked on are missing. */
data class ProgressInCourse(
    val userId: UUID,
    val contentId: UUID,
    val initialLearningInterval: Int?,
    val learningInterval: Int?,
    val lastLearnedAt: OffsetDateTime?,
)

data class ProgressRow(
    val contentId: UUID,
    val courseId: UUID,
    val initialLearningInterval: Int?,
    val learningInterval: Int?,
    val lastLearnedAt: OffsetDateTime?,
)

interface ItemRepository : MeitrexRepository<ItemEntity, UUID> {
    @Query("select i from ItemEntity i where i.content.id in :contentIds order by i.position")
    fun findByContents(contentIds: Collection<UUID>): List<ItemEntity>

    @Query("select new $PACKAGE.persistence.ItemContent(i.id, i.content.id) from ItemEntity i where i.id in :itemIds")
    fun contentsOf(itemIds: Collection<UUID>): List<ItemContent>
}

data class ItemContent(val itemId: UUID, val contentId: UUID)

interface SkillRepository : MeitrexRepository<SkillEntity, UUID> {
    fun findByCourseId(courseId: UUID): List<SkillEntity>

    @Query("select distinct new $PACKAGE.persistence.SkillUse(c.courseId, s) from ContentEntity c join c.items i join i.skills s where c.courseId in :courseIds")
    fun usedInCourses(courseIds: Collection<UUID>): List<SkillUse>

    @Query("select distinct new $PACKAGE.persistence.SkillUse(c.chapterId, s) from ContentEntity c join c.items i join i.skills s where c.chapterId in :chapterIds")
    fun usedInChapters(chapterIds: Collection<UUID>): List<SkillUse>
}

/** A skill and the course or chapter it is used in. */
data class SkillUse(val usedIn: UUID, val skill: SkillEntity)

interface SectionRepository : MeitrexRepository<SectionEntity, UUID> {
    @Query("select s from SectionEntity s where s.chapterId in :chapterIds order by s.position, s.id")
    fun findByChapters(chapterIds: Collection<UUID>): List<SectionEntity>

    fun findByCourseIdOrderByPosition(courseId: UUID): List<SectionEntity>

    @Query("select coalesce(max(s.position), -1) + 1 from SectionEntity s where s.chapterId = :chapterId")
    fun nextPosition(chapterId: UUID): Int

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SectionEntity s where s.id = :id")
    fun findLocked(id: UUID): SectionEntity?

    /** Always in the same order, so that two of these never wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SectionEntity s where s.chapterId = :chapterId order by s.id")
    fun findLockedByChapter(chapterId: UUID): List<SectionEntity>

    @Query("select s.chapterId from SectionEntity s where s.id = :id")
    fun chapterIdOf(id: UUID): UUID?

    @Query("select s.courseId from SectionEntity s where s.id = :id")
    fun courseIdOf(id: UUID): UUID?
}

interface StageRepository : MeitrexRepository<StageEntity, UUID> {
    @Query("select new $PACKAGE.service.StagePosition(s.id, s.section.id, s.section.chapterId, s.section.courseId, s.position) from StageEntity s where s.section.courseId in :courseIds")
    fun positionsByCourses(courseIds: Collection<UUID>): List<StagePosition>

    @Query("select new $PACKAGE.service.StagePosition(s.id, s.section.id, s.section.chapterId, s.section.courseId, s.position) from StageEntity s where s.id in :stageIds")
    fun positionsByIds(stageIds: Collection<UUID>): List<StagePosition>

    @Query("select new $PACKAGE.service.StagePosition(s.id, s.section.id, s.section.chapterId, s.section.courseId, s.position) from StageEntity s where s.section.chapterId = :chapterId")
    fun positionsByChapter(chapterId: UUID): List<StagePosition>
}

interface ProgressRepository : MeitrexRepository<ProgressEntity, ProgressId> {
    @Query(
        """select new $PACKAGE.persistence.ProgressInCourse(p.id.userId, c.id, c.initialLearningInterval, p.learningInterval, p.lastLearnedAt)
           from ProgressEntity p join ContentEntity c on c.id = p.id.contentId
           where c.courseId = :courseId and p.id.userId in :userIds""",
    )
    fun findInCourse(courseId: UUID, userIds: Collection<UUID>): List<ProgressInCourse>

    @Query(
        """select p.id from ProgressEntity p join ContentEntity c on c.id = p.id.contentId
           where c.chapterId = :chapterId and p.id.userId in :userIds and p.lastLearnedAt is not null""",
    )
    fun learnedInChapter(chapterId: UUID, userIds: Collection<UUID>): List<ProgressId>
}

interface ProgressLogRepository : MeitrexRepository<ProgressLogEntity, Long> {
    fun existsByEventId(eventId: UUID): Boolean

    @Query("select l from ProgressLogEntity l where l.userId = :userId and l.contentId in :contentIds order by l.loggedAt desc, l.id desc")
    fun findNewestFirst(userId: UUID, contentIds: Collection<UUID>): List<ProgressLogEntity>

    @Query(
        """select l from ProgressLogEntity l join ContentEntity c on c.id = l.contentId
           where c.courseId = :courseId and l.userId in :userIds order by l.loggedAt desc, l.id desc""",
    )
    fun findInCourseNewestFirst(courseId: UUID, userIds: Collection<UUID>): List<ProgressLogEntity>
}
