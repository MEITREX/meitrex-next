package de.unistuttgart.iste.meitrex.course.service

import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.course.KEEP_FORMER_MEMBERS_DAYS
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Remembers who left a course, and has what they did there deleted once the time that lecturers set is over. */
@Component
@Transactional
class FormerMembers(private val jdbc: JdbcClient, private val settings: SettingsService, private val events: DomainEvents) {
    fun remember(userId: UUID, courseId: UUID) {
        jdbc.sql(
            """insert into course.former_member (user_id, course_id, left_at) values (?, ?, now())
               on conflict (user_id, course_id) do update set left_at = excluded.left_at""",
        ).params(userId, courseId).update()
    }

    /** They are members again. */
    fun forget(userIds: Collection<UUID>, courseId: UUID) {
        jdbc.sql("delete from course.former_member where course_id = :courseId and user_id = any(:userIds::uuid[])")
            .param("courseId", courseId).param("userIds", userIds.toSqlArray()).update()
    }

    /**
     * Has a limited number of people for each run, because every module starts to work on every event at once; what is
     * left has its turn in the next run. Another replica that runs at the same time takes others.
     */
    @Scheduled(cron = "\${meitrex.course.former-members-cron:0 */5 2-4 * * *}")
    fun deleteDue() {
        val courseIds = jdbc.sql("select distinct course_id from course.former_member").query(UUID::class.java).list().filterNotNull()
        if (courseIds.isEmpty()) return
        jdbc.sql(
            """delete from course.former_member f using (
                   select user_id, course_id from course.former_member join unnest(:courseIds::uuid[], :days::int[]) keep (course_id, days) using (course_id)
                   where left_at <= now() - make_interval(days => keep.days)
                   order by left_at limit $PEOPLE_PER_RUN for update of former_member skip locked
               ) due where f.user_id = due.user_id and f.course_id = due.course_id returning f.user_id, f.course_id""",
        ).param("courseIds", courseIds.toSqlArray()).param("days", courseIds.map { settings.get(KEEP_FORMER_MEMBERS_DAYS, it) }.toSqlArray())
            .query { row, _ -> UserDataDeletionEvent(row.getObject(1, UUID::class.java), row.getObject(2, UUID::class.java)) }.list()
            .forEach { events.publish(it!!) }
    }

    /**
     * A course may lose its only administrator here; super users can still manage it. The event for one course comes from
     * [deleteDue], after which nothing about the user is left in this module.
     */
    @ApplicationModuleListener
    fun on(event: UserDataDeletionEvent) {
        if (event.courseId != null) return
        jdbc.sql("delete from course.membership where user_id = ? returning course_id, role").param(event.userId)
            .query { row, _ -> row.getObject(1, UUID::class.java) to UserRoleInCourse.valueOf(row.getString(2)) }.list()
            .forEach { events.publish(UserCourseMembershipChangedEvent(event.userId, it!!.first, previousRole = it.second, newRole = null)) }
        jdbc.sql("delete from course.former_member where user_id = ?").param(event.userId).update()
    }

    private companion object {
        const val PEOPLE_PER_RUN = 100
    }
}

internal fun Collection<Any>.toSqlArray() = joinToString(",", "{", "}")
