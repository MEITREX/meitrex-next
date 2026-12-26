package de.unistuttgart.iste.meitrex.notification

import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.generated.dto.NotificationData
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Types
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Plain SQL instead of entities: every operation works on sets of rows. What has the same source and merge key, and was read
 * at the same time or not yet, is one entry for the user, under the id of its oldest notification.
 */
@Repository
class NotificationRepository(private val jdbc: JdbcClient, private val template: JdbcTemplate) {
    /** Stores what [event] says for [recipients]. False if it is stored already, or withdrawn for all of them. */
    fun insert(event: NotificationEvent, title: String, href: String, recipients: Collection<UUID>): Boolean {
        val entitled = event.objectId?.let { recipients - withdrawnFor(it, recipients, event.timestamp) } ?: recipients
        if (entitled.isEmpty()) return false
        val inserted = jdbc.sql(
            """insert into notification.notification
               (id, course_id, source, object_id, merge_key, title, merged_title, description, href, created_at)
               values (:id, :course, :source, :object, :mergeKey, :title, :mergedTitle, :description, :href, :createdAt) on conflict do nothing""",
        ).param("id", event.eventId).param("course", event.courseId, Types.OTHER).param("source", event.serverSource.name)
            .param("object", event.objectId, Types.OTHER).param("mergeKey", event.mergeKey ?: event.eventId)
            .param("title", title).param("mergedTitle", event.mergedTitle, Types.VARCHAR)
            .param("description", event.message).param("href", href).param("createdAt", event.timestamp).update()
        if (inserted == 0) return false
        template.update("insert into notification.recipient (notification_id, user_id) select ?, unnest(?)") { statement ->
            statement.setObject(1, event.eventId)
            statement.setArray(2, statement.connection.createArrayOf("uuid", entitled.toTypedArray()))
        }
        return true
    }

    /** Announces the notification to every replica once the current transaction commits. */
    fun signal(id: UUID) {
        jdbc.sql("select pg_notify('$CHANNEL', ?)").param(id.toString()).query().listOfRows()
    }

    /** Deletes what is there about the objects, and remembers it for what may still arrive. */
    fun withdraw(objectIds: List<UUID>, userIds: List<UUID>?, at: OffsetDateTime) {
        val keys = if (userIds == null) objectIds else objectIds.flatMap { id -> userIds.map { withdrawalKey(id, it) } }
        objectIds.distinct().sorted().forEach(::lock)
        template.batchUpdate(
            """insert into notification.withdrawal (key, withdrawn_at) values (?, ?)
               on conflict (key) do update set withdrawn_at = greatest(withdrawal.withdrawn_at, excluded.withdrawn_at)""",
            keys.distinct().map { arrayOf<Any>(it, at) },
        )
        if (userIds == null) {
            jdbc.sql("delete from notification.notification where object_id = any(:objects::uuid[]) and created_at <= :at")
                .param("objects", objectIds.toArrayLiteral()).param("at", at).update()
        } else {
            jdbc.sql(
                """delete from notification.recipient r using notification.notification n where n.id = r.notification_id
                   and n.object_id = any(:objects::uuid[]) and r.user_id = any(:users::uuid[]) and n.created_at <= :at""",
            ).param("objects", objectIds.toArrayLiteral()).param("users", userIds.toArrayLiteral()).param("at", at).update()
        }
    }

    private fun withdrawnFor(objectId: UUID, recipients: Collection<UUID>, publishedAt: OffsetDateTime): Set<UUID> {
        lock(objectId)
        val userByKey = recipients.associateBy { withdrawalKey(objectId, it) }
        val withdrawn = jdbc.sql("select key from notification.withdrawal where key = any(:keys::uuid[]) and withdrawn_at >= :at")
            .param("keys", (userByKey.keys + objectId).toArrayLiteral()).param("at", publishedAt).query(UUID::class.java).set()
        return if (objectId in withdrawn) recipients.toSet() else withdrawn.mapNotNull { userByKey[it] }.toSet()
    }

    /** Not the id of the user itself, which would have to be deleted with the user. */
    private fun withdrawalKey(objectId: UUID, userId: UUID) = UUID.nameUUIDFromBytes("$objectId $userId".toByteArray())

    /** A notification and its withdrawal may be handled at the same time. */
    private fun lock(objectId: UUID) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))").param("notification $objectId").query().listOfRows()
    }

    /**
     * The newest [LIST_LIMIT] unread and as many read ones, newest first. Unread ones have their own limit, so that
     * recent read ones do not hide them from a user interface that counts them in this list.
     */
    fun findByUser(userId: UUID): List<NotificationData> = jdbc.sql(
        """select * from (
             select *, row_number() over (partition by read_at is null order by created_at desc, id) as position
             from ($ENTRIES where r.user_id = ? $PER_ENTRY) entry
           ) numbered where position <= $LIST_LIMIT order by created_at desc, id""",
    ).param(userId).query { row, _ -> row.toNotification() }.list()

    /** The entry to which the notification belongs as each of [userIds] sees it; users who did not receive it are left out. */
    fun findForUsers(id: UUID, userIds: Collection<UUID>): Map<UUID, NotificationData> = jdbc.sql(
        """$ENTRIES join notification.notification added on added.source = n.source and added.merge_key = n.merge_key
           where added.id = :id and r.user_id in (:userIds) $PER_ENTRY having bool_or(n.id = :id)""",
    ).param("id", id).param("userIds", userIds)
        .query { row, _ -> row.getObject("user_id", UUID::class.java) to row.toNotification() }.list().toMap()

    fun countUnread(userId: UUID): Int = jdbc.sql(
        """select count(distinct (n.source, n.merge_key)) from notification.recipient r join notification.notification n on n.id = r.notification_id
           where r.user_id = ? and r.read_at is null""",
    ).param(userId).query { row, _ -> row.getInt(1) }.single()

    fun markAllRead(userId: UUID): Int =
        jdbc.sql("update notification.recipient set read_at = now() where user_id = ? and read_at is null").param(userId).update()

    fun markRead(userId: UUID, id: UUID): Int = jdbc.sql(
        "update notification.recipient r set read_at = now() from $ENTRY_OF where $IN_ENTRY and r.read_at is null",
    ).params(userId, id).update()

    fun deleteAll(userId: UUID): Int = jdbc.sql("delete from notification.recipient where user_id = ?").param(userId).update()

    fun delete(userId: UUID, id: UUID): Int = jdbc.sql("delete from notification.recipient r using $ENTRY_OF where $IN_ENTRY").params(userId, id).update()

    /** In [courseId] or, if it is null, everywhere; with the notifications that nobody else has received. */
    fun deleteOfUser(userId: UUID, courseId: UUID?) {
        val inCourse = if (courseId == null) "" else "and notification_id in (select id from notification.notification where course_id = :courseId)"
        val received = jdbc.sql("delete from notification.recipient where user_id = :userId $inCourse returning notification_id")
            .param("userId", userId).param("courseId", courseId, Types.OTHER).query(UUID::class.java).list().filterNotNull()
        jdbc.sql(
            """delete from notification.notification n where id = any(:ids::uuid[])
               and not exists (select 1 from notification.recipient r where r.notification_id = n.id)""",
        ).param("ids", received.toArrayLiteral()).update()
    }

    fun deleteByCourse(courseId: UUID): Int =
        jdbc.sql("delete from notification.notification where course_id = ?").param(courseId).update()

    /** Also removes what every recipient has deleted. */
    fun deleteOlderThan(limit: OffsetDateTime): Int = jdbc.sql(
        """delete from notification.notification n where created_at < ?
           or not exists (select 1 from notification.recipient r where r.notification_id = n.id)""",
    ).param(limit).update()

    fun forgetWithdrawalsBefore(limit: OffsetDateTime): Int =
        jdbc.sql("delete from notification.withdrawal where withdrawn_at < ?").param(limit).update()

    private fun Collection<UUID>.toArrayLiteral() = joinToString(",", "{", "}")

    private fun ResultSet.toNotification() = NotificationData(
        id = getObject("id", UUID::class.java),
        title = getString("merged_title")?.takeIf { getInt("notifications") > 1 }?.replaceFirst("#", getInt("notifications").toString()) ?: getString("title"),
        description = getString("description"),
        href = getString("href"),
        createdAt = getObject("created_at", OffsetDateTime::class.java),
        read = getObject("read_at") != null,
    )

    companion object {
        const val LIST_LIMIT = 100
        const val CHANNEL = "meitrex_notification"

        private const val OLDEST = "order by n.created_at, n.id"
        private const val NEWEST = "order by n.created_at desc, n.id desc"

        /** One row for each entry of a list; the statement ends with [PER_ENTRY]. */
        private const val ENTRIES = """select r.user_id, r.read_at, count(*) as notifications, max(n.created_at) as created_at,
             (array_agg(n.id $OLDEST))[1] as id, (array_agg(n.href $OLDEST))[1] as href,
             (array_agg(n.title $NEWEST))[1] as title, (array_agg(n.merged_title $NEWEST))[1] as merged_title,
             (array_agg(n.description $NEWEST))[1] as description
           from notification.recipient r join notification.notification n on n.id = r.notification_id"""
        private const val PER_ENTRY = "group by r.user_id, r.read_at, n.source, n.merge_key"

        /** What a user has received in the entry with a notification. Takes the ids of both. */
        private const val ENTRY_OF = """notification.notification n, (
             select r.user_id, r.read_at, n.source, n.merge_key from notification.recipient r
             join notification.notification n on n.id = r.notification_id where r.user_id = ? and n.id = ?
           ) entry"""
        private const val IN_ENTRY = """n.id = r.notification_id and r.user_id = entry.user_id and r.read_at is not distinct from entry.read_at
             and n.source = entry.source and n.merge_key = entry.merge_key"""
    }
}
