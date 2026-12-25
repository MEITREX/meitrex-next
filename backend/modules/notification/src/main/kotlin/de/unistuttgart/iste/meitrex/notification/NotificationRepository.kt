package de.unistuttgart.iste.meitrex.notification

import de.unistuttgart.iste.meitrex.generated.dto.NotificationData
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Types
import java.time.OffsetDateTime
import java.util.UUID

/** Plain SQL instead of entities: every operation works on sets of rows. */
@Repository
class NotificationRepository(private val jdbc: JdbcClient, private val template: JdbcTemplate) {
    /** False if the notification is stored already. */
    fun insert(notification: NotificationData, courseId: UUID?, recipients: Collection<UUID>): Boolean {
        val inserted = jdbc.sql(
            """insert into notification.notification (id, course_id, title, description, href, created_at)
               values (:id, :course, :title, :description, :href, :createdAt) on conflict do nothing""",
        ).param("id", notification.id).param("course", courseId, Types.OTHER).param("title", notification.title)
            .param("description", notification.description).param("href", notification.href).param("createdAt", notification.createdAt).update()
        if (inserted == 0) return false
        template.update("insert into notification.recipient (notification_id, user_id) select ?, unnest(?)") { statement ->
            statement.setObject(1, notification.id)
            statement.setArray(2, statement.connection.createArrayOf("uuid", recipients.toTypedArray()))
        }
        return true
    }

    /** Announces the notification to every replica once the current transaction commits. */
    fun signal(id: UUID) {
        jdbc.sql("select pg_notify('$CHANNEL', ?)").param(id.toString()).query().listOfRows()
    }

    /**
     * The newest [LIST_LIMIT] unread and as many read ones, newest first. Unread ones have their own limit, so that
     * recent read ones do not hide them from a user interface that counts them in this list.
     */
    fun findByUser(userId: UUID): List<NotificationData> = jdbc.sql(
        """select * from (
             select n.*, r.read_at, row_number() over (partition by r.read_at is null order by n.created_at desc, n.id) as position
             from notification.recipient r join notification.notification n on n.id = r.notification_id where r.user_id = ?
           ) numbered where position <= $LIST_LIMIT order by created_at desc, id""",
    ).param(userId).query { row, _ -> row.toNotification() }.list()

    /** The notification as each of [userIds] sees it; users who did not receive it are left out. */
    fun findForUsers(id: UUID, userIds: Collection<UUID>): Map<UUID, NotificationData> = jdbc.sql(
        """select n.*, r.read_at, r.user_id from notification.recipient r join notification.notification n on n.id = r.notification_id
           where n.id = :id and r.user_id in (:userIds)""",
    ).param("id", id).param("userIds", userIds)
        .query { row, _ -> row.getObject("user_id", UUID::class.java) to row.toNotification() }.list().toMap()

    fun countUnread(userId: UUID): Int =
        jdbc.sql("select count(*) from notification.recipient where user_id = ? and read_at is null")
            .param(userId).query { row, _ -> row.getInt(1) }.single()

    fun markAllRead(userId: UUID): Int =
        jdbc.sql("update notification.recipient set read_at = now() where user_id = ? and read_at is null").param(userId).update()

    fun markRead(userId: UUID, id: UUID): Int =
        jdbc.sql("update notification.recipient set read_at = coalesce(read_at, now()) where user_id = ? and notification_id = ?")
            .params(userId, id).update()

    fun deleteAll(userId: UUID): Int = jdbc.sql("delete from notification.recipient where user_id = ?").param(userId).update()

    fun delete(userId: UUID, id: UUID): Int =
        jdbc.sql("delete from notification.recipient where user_id = ? and notification_id = ?").params(userId, id).update()

    /** In [courseId] or, if it is null, everywhere; with the notifications that nobody else has received. */
    fun deleteOfUser(userId: UUID, courseId: UUID?) {
        val inCourse = if (courseId == null) "" else "and notification_id in (select id from notification.notification where course_id = :courseId)"
        val received = jdbc.sql("delete from notification.recipient where user_id = :userId $inCourse returning notification_id")
            .param("userId", userId).param("courseId", courseId, Types.OTHER).query(UUID::class.java).list()
        jdbc.sql(
            """delete from notification.notification n where id = any(:ids::uuid[])
               and not exists (select 1 from notification.recipient r where r.notification_id = n.id)""",
        ).param("ids", received.joinToString(",", "{", "}")).update()
    }

    fun deleteByCourse(courseId: UUID): Int =
        jdbc.sql("delete from notification.notification where course_id = ?").param(courseId).update()

    /** Also removes what every recipient has deleted. */
    fun deleteOlderThan(limit: OffsetDateTime): Int = jdbc.sql(
        """delete from notification.notification n where created_at < ?
           or not exists (select 1 from notification.recipient r where r.notification_id = n.id)""",
    ).param(limit).update()

    private fun ResultSet.toNotification() = NotificationData(
        id = getObject("id", UUID::class.java),
        title = getString("title"),
        description = getString("description"),
        href = getString("href"),
        createdAt = getObject("created_at", OffsetDateTime::class.java),
        read = getObject("read_at") != null,
    )

    companion object {
        const val LIST_LIMIT = 100
        const val CHANNEL = "meitrex_notification"
    }
}
