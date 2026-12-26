package de.unistuttgart.iste.meitrex.contracts.user

import de.unistuttgart.iste.meitrex.generated.dto.PublicUserInfo
import de.unistuttgart.iste.meitrex.generated.dto.Settings
import de.unistuttgart.iste.meitrex.generated.dto.UserAttribute
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import java.util.UUID

/** What other users see: the nickname, or the user name of somebody who has not chosen one. */
val PublicUserInfo.displayName: String get() = nickname.ifBlank { userName.orEmpty() }

class FoundUser(val id: UUID, val foundBy: UserAttribute)

/** Implemented by the user module. */
interface UserApi {
    /**
     * For signing a user in with each request, not for showing names: also notes that the user was here today. Empty for
     * users without a nickname. Throws `AccountDeletedException` while the data of the user is being deleted.
     * [userName] is that of the token; nobody else keeps a nickname that looks like it.
     */
    fun nickname(userId: UUID, userName: String = ""): String

    /**
     * Result has the order of [ids]; null where the user does not exist. The realm roles take one request to Keycloak
     * for each user, so do not use this for a whole course.
     */
    fun userInfos(ids: List<UUID>): List<UserInfo?>

    fun publicUserInfos(ids: List<UUID>): List<PublicUserInfo?>

    /**
     * The users whose user name, e-mail address or id is exactly one of [entries], ignoring case, by the entry as given.
     * An entry with "@" is an e-mail address, and only finds somebody who has confirmed that it is theirs: users may choose
     * their user name and enter any address. Entries that nobody has are missing. Always asks Keycloak, and fails if it does
     * not answer. Tells whether somebody has an account, so check first that the caller may know.
     */
    fun findUsers(entries: Collection<String>): Map<String, FoundUser>

    /**
     * Exactly one entry for each of [userIds], in their order. Users who have not chosen anything, or are not known, get
     * the defaults of the installation.
     */
    fun settings(userIds: List<UUID>): List<Settings>
}
