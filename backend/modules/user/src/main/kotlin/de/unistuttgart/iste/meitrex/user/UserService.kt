package de.unistuttgart.iste.meitrex.user

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.UserRenamedEvent
import de.unistuttgart.iste.meitrex.contracts.user.FoundUser
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.contracts.user.displayName
import de.unistuttgart.iste.meitrex.generated.dto.GlobalUserRole
import de.unistuttgart.iste.meitrex.generated.dto.PublicUserInfo
import de.unistuttgart.iste.meitrex.generated.dto.Settings
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.LimitReachedException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.lang.Character.UnicodeScript
import java.text.Normalizer
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@Service
class UserService(
    private val keycloak: KeycloakClient,
    private val nicknames: NicknameRepository,
    private val accounts: AccountRepository,
    private val preferences: PreferencesService,
    private val events: DomainEvents,
    private val transaction: TransactionTemplate,
) : UserApi {
    /** How often each user has asked for a nickname lately, as every time costs a request to Keycloak. */
    private val nicknameAttempts: Cache<UUID, AtomicInteger> =
        Caffeine.newBuilder().maximumSize(50_000).expireAfterWrite(Duration.ofHours(1)).build()

    override fun nickname(userId: UUID, userName: String): String {
        val visit = accounts.visit(userId)
        if (visit.isFirstToday && userName.isNotEmpty()) renameWhoIsCalled(userName, userId)
        return visit.nickname
    }

    /**
     * Somebody may have a nickname that is the user name of an account which Keycloak has got only now, or which only looks
     * like one. The account keeps its name, and the nickname gets a number.
     */
    private fun renameWhoIsCalled(userName: String, owner: UUID) {
        val other = nicknames.findOfOthers(lookOf(userName), owner) ?: return
        for (number in 2..MAX_NICKNAME) {
            val name = "${other.nickname} ($number)"
            if (nicknames.findOfOthers(lookOf(name), other.id) != null) continue
            val notification = NotificationEvent(
                courseId = null, userIds = listOf(other.id), ServerSource.COURSE, title = "Your nickname is now \"$name\"", link = "/settings/nickname",
                message = "Somebody has the user name \"${other.nickname}\" or one that looks like it. You can choose another nickname.",
            )
            try {
                return rename(other.id, name, notification)
            } catch (_: DataIntegrityViolationException) {
                continue // taken in this moment
            }
        }
    }

    private fun rename(id: UUID, name: String, notification: NotificationEvent? = null) = transaction.executeWithoutResult {
        nicknames.save(NicknameEntity(id, name))
        events.publish(UserRenamedEvent(id, name))
        notification?.let(events::publish)
    }

    override fun userInfos(ids: List<UUID>): List<UserInfo?> = userInfos(ids, withRoles = true)

    /** Roles take one request per user to Keycloak, so leave them out where nobody looks at them. */
    fun userInfos(ids: List<UUID>, withRoles: Boolean, evenIfDeleted: Boolean = false): List<UserInfo?> {
        val users = keycloak.users(ids)
        val infos = accounts.nicknames(users.keys, evenIfDeleted).mapValues { (id, nickname) ->
            val user = users.getValue(id)
            val roles = if (withRoles) keycloak.roles(id) else emptySet()
            UserInfo(id, user.userName, user.firstName, user.lastName, nickname, roles.toDto())
        }
        return ids.map { infos[it] }
    }

    override fun findUsers(entries: Collection<String>): Map<String, FoundUser> =
        keycloak.find(entries).mapValues { (_, match) -> FoundUser(match.user.id, match.foundBy) }

    override fun publicUserInfos(ids: List<UUID>): List<PublicUserInfo?> = publicUserInfosById(ids).let { infos -> ids.map { infos[it] } }

    /**
     * The user name only of those who have no nickname: it often says who somebody is, which a nickname is there to hide.
     * Without deleted users, whom Keycloak or what is remembered of it may still know.
     */
    fun publicUserInfosById(ids: Collection<UUID>): Map<UUID, PublicUserInfo> {
        val users = keycloak.users(ids)
        return accounts.nicknames(users.keys).mapValues { (id, nickname) ->
            PublicUserInfo(id, users.getValue(id).userName.takeIf { nickname.isEmpty() }, nickname)
        }
    }

    /** For ids that come from a client: only asks Keycloak about those the platform knows, not about any made-up id. */
    fun publicUserInfosOfKnown(ids: List<UUID>): List<PublicUserInfo?> =
        publicUserInfosById(accounts.known(ids)).let { infos -> ids.map { infos[it] } }

    /**
     * What those who teach a course may know of people who were added and have not opened it yet: what was typed to add
     * them, in place of the user name. An id says nothing to people, so then it is the name that everybody sees.
     */
    fun infosFromEntries(entries: Map<UUID, String>): List<UserInfo> = publicUserInfosById(entries.keys).values.map { user ->
        val entry = entries.getValue(user.id).takeUnless { it.equals(user.id.toString(), ignoreCase = true) }
        UserInfo(user.id, entry ?: user.displayName, firstName = "", lastName = "", user.nickname, realmRoles = emptyList())
    }

    /** Blank removes the nickname. Nobody can have the name of somebody else, or one that looks like it. */
    fun setNickname(user: LoggedInUser, nickname: String): UserInfo {
        // what looks the same is the same
        val name = Normalizer.normalize(nickname, Normalizer.Form.NFKC).replace(VARIATIONS, "").trim().replace(SPACES, " ")
        if (name.length > MAX_NICKNAME) throw InvalidInputException("A nickname can have at most $MAX_NICKNAME characters.")
        if (name.any { it.category in FORBIDDEN || it in BLANK } || INVISIBLE.containsMatchIn(name)) throw InvalidInputException("A nickname cannot contain invisible characters.")
        name.codePoints().filter { UnicodeScript.of(it) !in SCRIPTS }.findFirst().ifPresent {
            throw InvalidInputException("A nickname cannot contain \"${Character.toString(it)}\".")
        }
        if (name.isNotEmpty()) {
            if (nicknameAttempts.get(user.id) { AtomicInteger() }.incrementAndGet() > MAX_ATTEMPTS) {
                throw LimitReachedException("You have changed your nickname very often. Please try again in an hour.")
            }
            for (userName in setOf(name, inLatinLetters(name))) {
                keycloak.ownerOfUserName(userName)?.let { if (it != user.id) throw nicknameTaken() }
            }
        }
        try {
            if (name.isNotEmpty()) rename(user.id, name) else transaction.executeWithoutResult {
                nicknames.deleteById(user.id)
                events.publish(UserRenamedEvent(user.id, user.userName))
            }
        } catch (_: DataIntegrityViolationException) {
            throw nicknameTaken()
        }
        return user.copy(nickname = name).toDto()
    }

    private fun nicknameTaken() = InvalidInputException("Somebody else already uses this name, or one that looks almost the same. Please choose another one.", "NICKNAME_TAKEN")

    override fun settings(userIds: List<UUID>): List<Settings> = preferences.find(userIds)

    private companion object {
        const val MAX_NICKNAME = 50

        /** In an hour. */
        const val MAX_ATTEMPTS = 30

        val SPACES = Regex("\\s+")

        /** Letters and symbols without a shape. */
        const val BLANK = "\u115F\u1160\u2800"

        /**
         * Which look an emoji or letter has; without them it looks almost the same. Joiners as well: keyboards add them in Persian
         * names and in emoji such as families, which then become several emoji.
         */
        val VARIATIONS = Regex("[\\x{FE00}-\\x{FE0F}\\x{E0100}-\\x{E01EF}\\x{200C}\\x{200D}]")

        /** Also those that take two chars, such as tags, and the grapheme joiner. */
        val INVISIBLE = Regex("[\\p{Cf}\\p{Cn}\\p{Cs}\\x{34F}]")

        /** Line breaks, and characters that reverse or hide text and so could fake another name. */
        val FORBIDDEN = setOf(CharCategory.CONTROL, CharCategory.FORMAT, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR)
    }
}

fun LoggedInUser.toDto() = UserInfo(id, userName, firstName, lastName, nickname, realmRoles.toDto())

private fun Set<LoggedInUser.RealmRole>.toDto() = map {
    when (it) {
        LoggedInUser.RealmRole.SUPER_USER -> GlobalUserRole.SUPER_USER
        LoggedInUser.RealmRole.COURSE_CREATOR -> GlobalUserRole.COURSE_CREATOR
    }
}
