package de.unistuttgart.iste.meitrex.course.persistence

import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.util.UUID

interface CourseRepository : MeitrexRepository<CourseEntity, UUID>, JpaSpecificationExecutor<CourseEntity>

/** Everything that returns chapters loads their course as well, because the DTO contains it. */
interface ChapterRepository : MeitrexRepository<ChapterEntity, UUID>, JpaSpecificationExecutor<ChapterEntity> {
    @EntityGraph(attributePaths = ["course"])
    override fun findAllById(ids: Iterable<UUID>): List<ChapterEntity>

    @EntityGraph(attributePaths = ["course"])
    override fun findAll(spec: Specification<ChapterEntity>, pageable: Pageable): Page<ChapterEntity>

    @Query("select c from ChapterEntity c join fetch c.course where c.course.id = :courseId order by c.number, c.id")
    fun findByCourse(courseId: UUID): List<ChapterEntity>

    /** Locked against the announcer, whose mark an update based on older values would undo. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ChapterEntity c where c.id = :chapterId")
    fun findForUpdate(chapterId: UUID): ChapterEntity?

    @Query("select c.course.id from ChapterEntity c where c.id = :chapterId")
    fun findCourseId(chapterId: UUID): UUID?

    @Query("select c.id from ChapterEntity c where c.course.id = :courseId")
    fun findIdsByCourse(courseId: UUID): List<UUID>
}

interface MembershipRepository : MeitrexRepository<MembershipEntity, MembershipId> {
    @Query(
        """select m from MembershipEntity m join fetch m.course c
           where m.id.userId in :userIds order by c.startDate desc, c.title, c.id""",
    )
    fun findByUsers(userIds: Collection<UUID>): List<MembershipEntity>

    @Query("select m from MembershipEntity m join fetch m.course where m.id.courseId = :courseId order by m.id.userId")
    fun findByCourse(courseId: UUID): List<MembershipEntity>

    @Query("select m from MembershipEntity m join fetch m.course where m.id.courseId = :courseId and m.id.userId in :userIds")
    fun findByCourseAndUsers(courseId: UUID, userIds: Collection<UUID>): List<MembershipEntity>

    @Query("select distinct m.id.userId from MembershipEntity m where m.id.userId in :userIds and m.id.courseId in :courseIds")
    fun findMembersAmong(userIds: Collection<UUID>, courseIds: Collection<UUID>): Set<UUID>

    @Query("select m.id.courseId as courseId, count(m) as members from MembershipEntity m where m.id.courseId in :courseIds group by m.id.courseId")
    fun countByCourses(courseIds: Collection<UUID>): List<MemberCount>

    /** Locks the rows, so that two administrators who leave at once cannot both see the other one. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """select m from MembershipEntity m where m.id.courseId = :courseId
           and m.role = de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse.ADMINISTRATOR order by m.id.userId""",
    )
    fun lockAdministrators(courseId: UUID): List<MembershipEntity>

    /** 0 if the user is a member already; safe when two requests come at once. */
    @Modifying(flushAutomatically = true)
    @Query(
        "insert into course.membership (user_id, course_id, role, added_as) values (:userId, :courseId, :role, :addedAs) on conflict do nothing",
        nativeQuery = true,
    )
    fun insertIfAbsent(userId: UUID, courseId: UUID, role: String, addedAs: String?): Int

    @Query("select m from MembershipEntity m where m.id.courseId = :courseId and m.addedAs is not null")
    fun findNotYetOpened(courseId: UUID): List<MembershipEntity>

    /** Only writes the first time. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update MembershipEntity m set m.addedAs = null where m.id.userId = :userId and m.id.courseId in :courseIds and m.addedAs is not null")
    fun noteOpened(userId: UUID, courseIds: Collection<UUID>): Int
}

interface MemberCount {
    val courseId: UUID
    val members: Long
}
