package de.unistuttgart.iste.meitrex.user

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.UserAccount
import de.unistuttgart.iste.meitrex.generated.dto.UserDeletion
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.AccountDeletedException
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClientException
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

/** What becomes of the account in Keycloak when the data of its user is deleted. */
enum class KeycloakAccount { KEPT, TO_DELETE, DELETED }

class Deletion(val since: OffsetDateTime, val account: KeycloakAccount)

class Visit(val nickname: String, val isFirstToday: Boolean)

/** Everybody the platform may have data of: who has signed in, and who was added to a course. */
@Repository
class AccountRepository(private val jdbc: JdbcClient) {
    /** Runs on every request, so it is one look-up, and one write for each user and day. */
    fun visit(id: UUID): Visit {
        val today = LocalDate.now()
        val (lastSeen, deleted, nickname) = jdbc.sql(
            """select a.last_seen, a.deleted_at is not null, n.nickname from (select cast(? as uuid) as id) u
               left join "user".account a on a.id = u.id left join "user".nickname n on n.id = u.id""",
        ).param(id).query { row, _ -> Triple(row.getObject(1, LocalDate::class.java), row.getBoolean(2), row.getString(3)) }.single()
        if (deleted) throw AccountDeletedException()
        if (lastSeen != today) {
            jdbc.sql(
                """insert into "user".account as a (id, first_seen, last_seen) values (:id, :today, :today)
                   on conflict (id) do update set last_seen = :today, missing_since = null where a.deleted_at is null""",
            ).param("id", id).param("today", today).update()
        }
        return Visit(nickname.orEmpty(), isFirstToday = lastSeen != today)
    }

    fun addIfAbsent(id: UUID) {
        jdbc.sql("""insert into "user".account (id, first_seen) values (?, ?) on conflict do nothing""").params(id, LocalDate.now()).update()
    }

    fun exists(id: UUID): Boolean =
        jdbc.sql("""select exists (select from "user".account where id = ?)""").param(id).query(Boolean::class.java).single()

    /** Those of [ids] the platform may have data of. */
    fun known(ids: Collection<UUID>): List<UUID> =
        ids("""select id from "user".account where id = any(cast(? as uuid[])) and deleted_at is null""", ids.toSqlArray())

    /** The nickname of each user, empty for those without one. Deleted users are missing, unless [evenIfDeleted]. */
    fun nicknames(ids: Collection<UUID>, evenIfDeleted: Boolean = false): Map<UUID, String> = jdbc.sql(
        """select u.id, coalesce(n.nickname, '') from unnest(cast(:ids as uuid[])) u(id)
           left join "user".account a on a.id = u.id left join "user".nickname n on n.id = u.id
           where :evenIfDeleted or a.deleted_at is null""",
    ).param("ids", ids.toSqlArray()).param("evenIfDeleted", evenIfDeleted)
        .query { row, _ -> row.getObject(1, UUID::class.java) to row.getString(2) }.list().toMap()

    private fun Collection<UUID>.toSqlArray() = joinToString(",", "{", "}")

    fun deletionOf(id: UUID): Deletion? =
        jdbc.sql("""select deleted_at, keycloak_account from "user".account where id = ? and deleted_at is not null""").param(id)
            .query { row, _ -> Deletion(row.getObject(1, OffsetDateTime::class.java), KeycloakAccount.valueOf(row.getString(2))) }
            .optional().orElse(null)

    /** Until commit nobody else starts a deletion, so that two people cannot rely on each other to stay. */
    fun lockDeletions() = jdbc.sql("select pg_advisory_xact_lock(hashtextextended('user.deletion', 0))").query { }

    /** False if the deletion has begun before. */
    fun markDeleted(id: UUID, account: KeycloakAccount): Boolean = jdbc.sql(
        """insert into "user".account as a (id, first_seen, deleted_at, keycloak_account) values (:id, :today, now(), :account)
           on conflict (id) do update set deleted_at = now(), keycloak_account = :account where a.deleted_at is null""",
    ).param("id", id).param("today", LocalDate.now()).param("account", account.name).update() == 1

    fun setKeycloakAccount(id: UUID, account: KeycloakAccount) {
        jdbc.sql("""update "user".account set keycloak_account = ? where id = ? and deleted_at is not null""").params(account.name, id).update()
    }

    fun toDeleteInKeycloak(): List<UUID> = ids("""select id from "user".account where keycloak_account = 'TO_DELETE' order by deleted_at""")

    /** Removes those whose deletion began before [time] and is done in Keycloak, and returns them. */
    fun removeDeletedBefore(time: OffsetDateTime): List<UUID> =
        ids("""delete from "user".account where deleted_at < ? and keycloak_account <> 'TO_DELETE' returning id""", time)

    fun existing(): List<UUID> = ids("""select id from "user".account where deleted_at is null order by id""")

    /** Accounts that have been missing in Keycloak since [day] or longer. */
    fun missingSince(day: LocalDate): Set<UUID> =
        ids("""select id from "user".account where deleted_at is null and missing_since <= ?""", day).toSet()

    /** Null for those who are back. */
    fun setMissing(ids: Collection<UUID>, since: LocalDate?) = ids.chunked(1000).forEach {
        jdbc.sql("""update "user".account set missing_since = cast(:since as date) where id in (:ids)""").param("since", since).param("ids", it).update()
    }

    private fun ids(sql: String, vararg params: Any) = jdbc.sql(sql).params(*params).query(UUID::class.java).list().filterNotNull()
}

@Component
class AccountListener(private val accounts: AccountRepository) {
    /** Lecturers also add people who never sign in. */
    @ApplicationModuleListener
    fun on(event: UserCourseMembershipChangedEvent) {
        if (event.newRole != null && event.userId != DELETED_USER) accounts.addIfAbsent(event.userId)
    }
}

/**
 * Deletes users with their data. A deletion begins in one transaction, with a mark that refuses the user from then on and
 * the event for the other modules. [finishDeletions] repeats the rest until it is done: the account in Keycloak, and after
 * a day the event once more, for answers that were still on their way. Then the mark goes, too.
 */
@Service
class AccountService(
    private val accounts: AccountRepository,
    private val nicknames: NicknameRepository,
    private val preferences: PreferencesRepository,
    private val keycloak: KeycloakClient,
    private val properties: KeycloakProperties,
    private val users: UserService,
    private val courses: CourseApi,
    private val settings: SettingsService,
    private val events: DomainEvents,
    private val transaction: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun find(entry: String): UserAccount? {
        // super users look for one person and see who it is, so an address that nobody has confirmed is good enough
        val id = keycloak.find(listOf(entry), alsoUnconfirmed = true)[entry]?.user?.id
            ?: runCatching { UUID.fromString(entry) }.getOrNull()?.takeIf(::hasData)
            ?: return null
        return UserAccount(
            id = id,
            user = users.userInfos(listOf(id), withRoles = true, evenIfDeleted = true).single(),
            numberOfCourses = courses.membershipsOfUser(id).size,
            soleAdministratorOf = soleAdministratorOf(id),
            deletedAt = accounts.deletionOf(id)?.since,
        )
    }

    private fun hasData(id: UUID) = id != DELETED_USER && (accounts.exists(id) || courses.membershipsOfUser(id).isNotEmpty())

    private fun soleAdministratorOf(id: UUID): List<Course> {
        val administered = courses.membershipsOfUser(id).filter { it.role == UserRoleInCourse.ADMINISTRATOR }.map { it.courseId }
        return courses.coursesByIds(administered.filterNot { hasAdministratorBesides(id, it) })
    }

    private fun hasAdministratorBesides(id: UUID, courseId: UUID) = courses.membershipsInCourse(courseId)
        .any { it.role == UserRoleInCourse.ADMINISTRATOR && it.userId != id && accounts.deletionOf(it.userId) == null }

    /** Whoever deletes somebody stays, so there is always a super user left. */
    fun delete(id: UUID, by: UUID): UserDeletion {
        if (id == by) throw InvalidInputException("You cannot delete yourself here. Another super user can do that.", "OWN_ACCOUNT")
        if (!hasData(id) && keycloak.find(listOf(id.toString())).isEmpty()) throw MeitrexNotFoundException("User", id)
        transaction.executeWithoutResult {
            accounts.lockDeletions()
            if (accounts.deletionOf(by) != null) throw AccountDeletedException()
            begin(id)
        }
        return finish(id)
    }

    fun deleteOwn(user: LoggedInUser): UserDeletion {
        if (!settings.get(SELF_DELETION)) throw FeatureDisabledException("Deleting your own account")
        // Keycloak tells only administrators of the realm who has a role, so nobody knows whether this is the last one
        if (user.isSuperUser) {
            throw InvalidInputException("Super users can only be deleted by another super user, so that one always remains.", "LAST_SUPER_USER")
        }
        transaction.executeWithoutResult {
            accounts.lockDeletions()
            val left = soleAdministratorOf(user.id)
            if (left.isNotEmpty()) {
                throw InvalidInputException(
                    "You are the only administrator of ${left.joinToString { "\"${it.title}\"" }}. Name another one or delete the course first.",
                    "SOLE_COURSE_ADMINISTRATOR",
                )
            }
            begin(user.id)
        }
        return finish(user.id)
    }

    /** For an account that has been missing in Keycloak for long enough. */
    fun deleteMissing(id: UUID) {
        transaction.executeWithoutResult { begin(id, KeycloakAccount.DELETED) }
        keycloak.forget(id)
    }

    private fun begin(id: UUID, account: KeycloakAccount = if (properties.deleteAccounts) KeycloakAccount.TO_DELETE else KeycloakAccount.KEPT) {
        if (accounts.markDeleted(id, account)) deleteData(id)
    }

    private fun deleteData(id: UUID) {
        nicknames.deleteById(id)
        preferences.deleteById(id)
        events.publish(UserDataDeletionEvent(id, courseId = null))
    }

    private fun finish(id: UUID): UserDeletion {
        if (accounts.deletionOf(id)?.account == KeycloakAccount.TO_DELETE) deleteInKeycloak(id)
        keycloak.forget(id)
        return UserDeletion(accountDeleted = accounts.deletionOf(id)?.account != KeycloakAccount.KEPT)
    }

    /** False if Keycloak does not answer, so that this has to be tried again. */
    private fun deleteInKeycloak(id: UUID): Boolean = try {
        accounts.setKeycloakAccount(id, if (keycloak.delete(id)) KeycloakAccount.DELETED else KeycloakAccount.KEPT)
        true
    } catch (e: RestClientException) {
        log.warn("An account could not be deleted in Keycloak and will be tried again: {}", e.javaClass.simpleName)
        false
    }

    /** In this order, the mark stays until the next run even if Keycloak was out of order for days. No token lives longer. */
    fun finishDeletions() {
        transaction.executeWithoutResult {
            accounts.removeDeletedBefore(OffsetDateTime.now().minusDays(1)).forEach(::deleteData)
        }
        accounts.toDeleteInKeycloak().all(::deleteInKeycloak)
    }
}

@Component
class AccountJobs(
    private val service: AccountService,
    private val accounts: AccountRepository,
    private val keycloak: KeycloakClient,
    private val settings: SettingsService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "\${meitrex.user.deletion-interval:PT10M}")
    fun finishDeletions() = service.finishDeletions()

    /**
     * Keycloak tells nobody about deleted accounts, so it is asked every night. Each run deletes a limited number of people,
     * because every module works on every deletion; the others have their turn in the next run.
     */
    @Scheduled(cron = "\${meitrex.user.missing-accounts-cron:0 30 2-4 * * *}")
    fun deleteMissing() {
        if (!settings.get(MISSING_ACCOUNTS_ENABLED)) return
        val known = accounts.existing()
        val missing = try {
            keycloak.missing(known).toSet()
        } catch (e: RestClientException) {
            log.warn("Could not check which accounts still exist in Keycloak, trying again in the next run: {}", e.javaClass.simpleName)
            return
        }
        val today = LocalDate.now()
        val missingBefore = accounts.missingSince(today)
        val new = missing - missingBefore
        if (areTooMany(new.size, known.size)) {
            log.error(
                "{} of {} accounts have disappeared from Keycloak at once, so no data of missing accounts is deleted. " +
                    "Check the connection between Keycloak and its user directory. If the accounts were removed on purpose, " +
                    "raise the setting {} for a night.",
                new.size, known.size, MISSING_ACCOUNTS_LIMIT.key,
            )
            return
        }
        accounts.setMissing(missingBefore - missing, since = null)
        accounts.setMissing(new, since = today)
        val days = settings.get(MISSING_ACCOUNTS_KEEP_DAYS)
        val expired = (accounts.missingSince(today.minusDays(days.toLong())) intersect missing).take(PEOPLE_PER_RUN)
        expired.forEach(service::deleteMissing)
        if (missing.isNotEmpty()) {
            log.warn("{} accounts are missing in Keycloak. The data of {} is deleted now, that of the others after {} days.", missing.size, expired.size, days)
        }
    }

    private fun areTooMany(missing: Int, known: Int): Boolean {
        val percent = settings.get(MISSING_ACCOUNTS_LIMIT)
        return missing > MISSING_ACCOUNTS_TOLERATED && missing * 100L > known.toLong() * percent
    }

    private companion object {
        const val PEOPLE_PER_RUN = 200
    }
}
