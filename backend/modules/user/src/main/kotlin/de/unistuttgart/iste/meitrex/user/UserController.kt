package de.unistuttgart.iste.meitrex.user

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.hasAtLeastPermissionsOf
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Grading
import de.unistuttgart.iste.meitrex.generated.dto.PublicUserInfo
import de.unistuttgart.iste.meitrex.generated.dto.ScoreboardItem
import de.unistuttgart.iste.meitrex.generated.dto.Settings
import de.unistuttgart.iste.meitrex.generated.dto.SettingsInput
import de.unistuttgart.iste.meitrex.generated.dto.UserAccount
import de.unistuttgart.iste.meitrex.generated.dto.UserDeletion
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MissingGlobalPermissionsException
import de.unistuttgart.iste.meitrex.platform.security.requireGlobalPermission
import graphql.schema.DataFetchingEnvironment
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import java.util.UUID

@Controller
class UserController(
    private val users: UserService,
    private val preferences: PreferencesService,
    private val accounts: AccountService,
    private val courses: CourseApi,
) {
    @QueryMapping
    fun currentUserInfo(@ContextValue currentUser: LoggedInUser): UserInfo = currentUser.toDto()

    /** Every signed-in user may do this. */
    @QueryMapping
    fun findPublicUserInfos(@Argument ids: List<UUID>): List<PublicUserInfo?> {
        requireShortList(ids)
        return users.publicUserInfosOfKnown(ids)
    }

    @QueryMapping
    fun findUserInfos(@Argument ids: List<UUID>, @ContextValue currentUser: LoggedInUser, env: DataFetchingEnvironment): List<UserInfo?> {
        requireShortList(ids)
        val visible = currentUser.mayRead(ids.toSet())
        // the roles are nobody's business but the user's and the super users'
        val withRoles = currentUser.isSuperUser && env.selectionSet.contains("realmRoles")
        val infos = users.userInfos(visible.names, withRoles).filterNotNull() + users.infosFromEntries(visible.entries) + currentUser.toDto()
        return infos.associateBy { it.id }.let { byId -> ids.map { byId[it] } }
    }

    private fun requireShortList(ids: List<UUID?>) {
        if (ids.size > MAX_IDS) throw InvalidInputException("At most $MAX_IDS users can be requested at once.")
    }

    /** Of the others: whose real names somebody may read, and of whom only what was typed to add them to a course. */
    private class Visible(val names: List<UUID>, val entries: Map<UUID, String> = emptyMap())

    /**
     * Real names are for super users and for those who teach the user, once the user has joined or opened the course:
     * otherwise everybody with a course could learn every name by adding people to it. Tutors get null for people outside of
     * their courses, as somebody may just have left.
     */
    private fun LoggedInUser.mayRead(ids: Set<UUID>): Visible {
        val others = ids - id
        if (isSuperUser || others.isEmpty()) return Visible(others.toList())
        val taught = courseMemberships.filter { it.role.hasAtLeastPermissionsOf(UserRoleInCourse.TUTOR) }.map { it.courseId }
        if (taught.isEmpty()) throw MissingGlobalPermissionsException()
        val open = others.toMutableSet()
        val entries = mutableMapOf<UUID, String>()
        for (courseId in taught) {
            if (open.isEmpty()) break
            val added = courses.notYetOpenedBy(courseId)
            open -= courses.membershipsInCourse(courseId).map { it.userId }.toSet() - added.keys
            entries += added
        }
        return Visible((others - open).toList(), entries.filterKeys { it in open })
    }

    @MutationMapping
    fun setNickname(@Argument nickname: String, @ContextValue currentUser: LoggedInUser): UserInfo = users.setNickname(currentUser, nickname)

    @QueryMapping
    fun findUserSettings(@Argument userId: UUID?, @ContextValue currentUser: LoggedInUser): Settings {
        val id = userId ?: currentUser.id
        currentUser.requireSelfOrSuperUser(id)
        return preferences.find(listOf(id)).single()
    }

    @QueryMapping
    fun findUsersSettings(@Argument usersIds: List<UUID?>, @ContextValue currentUser: LoggedInUser): List<Settings> {
        requireShortList(usersIds)
        val ids = usersIds.filterNotNull()
        ids.forEach { currentUser.requireSelfOrSuperUser(it) }
        return preferences.find(ids)
    }

    @MutationMapping
    fun updateSettings(@Argument userId: UUID, @Argument input: SettingsInput, @ContextValue currentUser: LoggedInUser): Settings {
        currentUser.requireSelfOrSuperUser(userId)
        return preferences.update(userId, input)
    }

    @MutationMapping
    fun defaultSettings(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): Settings {
        currentUser.requireSelfOrSuperUser(userId)
        return preferences.reset(userId)
    }

    private fun LoggedInUser.requireSelfOrSuperUser(userId: UUID) {
        if (userId != id) requireGlobalPermission()
    }

    @QueryMapping
    fun findUserAccount(@Argument entry: String, @ContextValue currentUser: LoggedInUser): UserAccount? {
        currentUser.requireGlobalPermission()
        return accounts.find(entry.trim())
    }

    @MutationMapping
    fun deleteUser(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): UserDeletion {
        currentUser.requireGlobalPermission()
        return accounts.delete(userId, by = currentUser.id)
    }

    @MutationMapping
    fun deleteMyAccount(@ContextValue currentUser: LoggedInUser): UserDeletion = accounts.deleteOwn(currentUser)

    // whoever may see the parent may see who it is about

    @BatchMapping(typeName = "Grading", field = "student")
    fun studentOfGrading(gradings: List<Grading>) = usersOf(gradings) { it.studentId }

    @BatchMapping(typeName = "CourseMembership", field = "user")
    fun userOfMembership(memberships: List<CourseMembership>) = usersOf(memberships) { it.userId }

    @BatchMapping(typeName = "ScoreboardItem", field = "user")
    fun userOfScoreboardItem(items: List<ScoreboardItem>) = usersOf(items) { it.userId }

    private fun <T : Any> usersOf(parents: List<T>, userId: (T) -> UUID): Map<T, PublicUserInfo> {
        val infos = users.publicUserInfosById(parents.map(userId).toSet())
        return parents.mapNotNull { parent -> infos[userId(parent)]?.let { parent to it } }.toMap()
    }

    private companion object {
        /** Enough for a large course. */
        const val MAX_IDS = 1000
    }
}
