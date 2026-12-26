package de.unistuttgart.iste.meitrex.user

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.UserCourseMembershipChangedEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserRenamedEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.GlobalUserRole
import de.unistuttgart.iste.meitrex.generated.dto.Grading
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.AccountDeletedException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.membership
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import de.unistuttgart.iste.meitrex.user.StubServer.Answer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

@ModuleTest
class UserModuleTest(
    @Autowired val api: GraphQlApi,
    @Autowired val users: UserApi,
    @Autowired val controller: UserController,
    @Autowired val settings: SettingsService,
    @Autowired val jobs: AccountJobs,
    @Autowired val events: DomainEvents,
    @Autowired val published: PublishedEvents,
    @Autowired val jdbc: JdbcTemplate,
) {
    @MockkBean
    lateinit var courses: CourseApi

    private val known = mutableSetOf<UUID>()

    @BeforeEach
    fun keycloakKnowsUsers() {
        keycloak.requests.clear()
        keycloak.handler = { request ->
            fun user(id: UUID) = """{"id":"$id","username":"name-$id","firstName":"First","lastName":"Last"}"""
            when {
                request.path.endsWith("/token") -> Answer(200, """{"access_token":"t","expires_in":300}""")
                request.path.endsWith("/composite") -> Answer(200, """[{"name":"course-creator"},{"name":"offline_access"}]""")
                "username" in request.query ->
                    Answer(200, known.filter { "name-$it" == request.query.getValue("username").lowercase() }.joinToString(",", "[", "]") { user(it) })
                request.path.endsWith("/users") ->
                    Answer(200, request.query.getValue("search").removePrefix("id:").split(" ").map(UUID::fromString).filter { it in known }.joinToString(",", "[", "]") { user(it) })
                else -> UUID.fromString(request.path.substringAfterLast('/')).let {
                    when {
                        it !in known -> Answer(404, """{"error":"User not found"}""")
                        request.method == "DELETE" -> Answer(204).also { _ -> known -= it }
                        else -> Answer(200, user(it))
                    }
                }
            }
        }
    }

    @BeforeEach
    fun courseModuleKnowsMemberships() {
        every { courses.membershipsOfUser(any()) } answers { memberships.filter { it.userId == firstArg<UUID>() } }
        every { courses.notYetOpenedBy(any()) } returns emptyMap()
        every { courses.membershipsInCourse(any()) } answers { memberships.filter { it.courseId == firstArg<UUID>() } }
        every { courses.coursesByIds(any()) } answers { firstArg<List<UUID>>().map { mockk { every { id } returns it; every { title } returns "Testing" } } }
    }

    private val memberships = mutableListOf<CourseMembership>()

    private fun knownUser() = UUID.randomUUID().also { known += it }

    private fun GraphQlTester.Response.errorName() = run {
        var name: Any? = null
        errors().satisfy { name = it.single().extensions["exception"] }
        name
    }

    // --- names ---

    @Test
    fun `a new user has an empty nickname and can choose one`() {
        val user = testUser()
        assertThat(users.nickname(user.id)).isEmpty()
        fun set(name: String) = setNickname(user, name)

        set("  SwiftDino ").path("setNickname.nickname").entity(String::class.java).isEqualTo("SwiftDino")
        set("BraveDino").path("setNickname.firstName").entity(String::class.java).isEqualTo("Test")
        assertThat(users.nickname(user.id)).isEqualTo("BraveDino")

        assertThat(set("x".repeat(51)).errorName()).isEqualTo("InvalidInputException")
        assertThat(set("evil\u202Eoxe").errorName()).isEqualTo("InvalidInputException")
        assertThat(set("\u3164").errorName()).describedAs("looks empty").isEqualTo("InvalidInputException")
        set("").path("setNickname.nickname").entity(String::class.java).isEqualTo("")
        assertThat(published.of<UserRenamedEvent>().filter { it.userId == user.id }.map { it.name }).containsExactly("SwiftDino", "BraveDino", user.userName)
    }

    private fun setNickname(user: LoggedInUser, name: String) = api.asUser(user)
        .document("mutation(\$name: String!) { setNickname(nickname: \$name) { id nickname firstName } }").variable("name", name).execute()

    @Test
    fun `nobody takes the name of somebody else`() {
        val (anna, ben) = knownUser() to knownUser()
        setNickname(testUser(anna), "Rex-$anna").path("setNickname.nickname").hasValue()
        for (taken in listOf("Rex-$anna", "REX-$anna", " rex-$anna ", "name-$anna", "NAME-$anna", "\uFF2Eame-$anna")) {
            assertThat(setNickname(testUser(ben), taken).errorCode()).describedAs(taken).isEqualTo("NICKNAME_TAKEN")
        }
        assertThat(users.nickname(ben)).isEmpty()
        setNickname(testUser(ben), "Name-$ben").path("setNickname.nickname").entity(String::class.java).isEqualTo("Name-$ben")
        setNickname(testUser(anna), "REX-$anna").path("setNickname.nickname").entity(String::class.java).isEqualTo("REX-$anna")
        delete(anna)
        setNickname(testUser(ben), "rex-$anna").path("setNickname.nickname").entity(String::class.java).isEqualTo("rex-$anna")
    }

    @Test
    fun `a name that only looks different is taken, too`() {
        val (anna, ben) = knownUser() to knownUser()
        val suffix = anna.toString().filter(Char::isLetter).lowercase()
        setNickname(testUser(anna), "Bill O'Connor $suffix").path("setNickname.nickname").hasValue()
        val taken = listOf(
            "Bi1l O'Connor $suffix", "Β\u0456ll O’C\u043Ennor $suffix", "BILL \u041E'\u0421ONNOR $suffix",
            "nam\u0435-$anna", // "е" of a user name
        )
        for (name in taken) assertThat(setNickname(testUser(ben), name).errorCode()).describedAs(name).isEqualTo("NICKNAME_TAKEN")
        assertThat(setNickname(testUser(ben), "\u13F4ill").errorName()).describedAs("Cherokee").isEqualTo("InvalidInputException")
        for (name in listOf("Юлия $ben", "Müller-$ben", "太郎 $ben", "Σωκράτης $ben", "Zoë 🦖 $ben", "Ωmega $ben")) {
            setNickname(testUser(ben), name).path("setNickname.nickname").entity(String::class.java).isEqualTo(name)
        }
        for ((name, tidy) in listOf("علی\u200Cرضا $ben" to "علیرضا $ben", "👨\u200D👩\u200D👧 $ben" to "👨👩👧 $ben")) {
            setNickname(testUser(ben), name).path("setNickname.nickname").entity(String::class.java).isEqualTo(tidy)
        }
    }

    @Test
    fun `a user name comes before a nickname that somebody else had first`() {
        val (anna, impostor) = knownUser() to knownUser()
        val userName = "prof-${UUID.randomUUID()}"
        setNickname(testUser(impostor), userName.replace('p', 'р')).path("setNickname.nickname").hasValue()
        assertThat(users.nickname(anna, userName)).isEmpty()
        assertThat(users.nickname(impostor)).isEqualTo(userName.replace('p', 'р') + " (2)")
        assertThat(published.of<UserRenamedEvent>().last { it.userId == impostor }.name).endsWith(" (2)")
        assertThat(published.of<NotificationEvent>().single { it.userIds == listOf(impostor) }.title).contains(" (2)")
        setNickname(testUser(anna), userName).path("setNickname.nickname").hasValue()
    }

    @Test
    fun `nobody tries names without end`() {
        val user = testUser()
        val answers = List(31) { setNickname(user, "Try-$it-${user.id}") }
        answers[29].path("setNickname.nickname").hasValue()
        assertThat(answers[30].errorCode()).isEqualTo("LIMIT_REACHED")
        setNickname(user, "").path("setNickname.nickname").entity(String::class.java).isEqualTo("")
    }

    @Test
    fun `the current user comes from the token`() {
        api.asUser(superUser()).document("{ currentUserInfo { userName realmRoles } }").execute()
            .path("currentUserInfo.realmRoles").entityList(String::class.java).containsExactly("SUPER_USER")
    }

    @Test
    fun `everybody finds public names, in order and with null for unknown users`() {
        val (anna, ben) = knownUser() to knownUser()
        setNickname(testUser(ben), "Benni").path("setNickname.id").hasValue()
        val infos = users.publicUserInfos(listOf(ben, UUID.randomUUID(), anna))
        assertThat(infos.map { it?.nickname }).containsExactly("Benni", null, "")
        assertThat(infos.map { it?.userName }).describedAs("a nickname hides the user name").containsExactly(null, null, "name-$anna")
        users.nickname(anna)

        api.asUser(testUser()).document("{ findPublicUserInfos(ids: [\"$anna\", \"${UUID.randomUUID()}\"]) { userName } }").execute()
            .path("findPublicUserInfos[0].userName").entity(String::class.java).isEqualTo("name-$anna")
            .path("findPublicUserInfos[1]").valueIsNull()
    }

    @Test
    fun `made-up ids of a client do not reach Keycloak`() {
        val somebody = knownUser() // has an account, but the platform has never seen them
        val ids = List(100) { UUID.randomUUID() } + somebody
        api.asUser(testUser()).document("query(\$ids: [UUID!]!) { findPublicUserInfos(ids: \$ids) { id } }").variable("ids", ids.map { "$it" }).execute()
            .path("findPublicUserInfos").entityList(Any::class.java).get().let { assertThat(it).hasSize(101).containsOnlyNulls() }
        assertThat(keycloak.requests).isEmpty()
    }

    @Test
    fun `roles are read from Keycloak only if they are asked for`() {
        val ben = knownUser()
        api.asUser(testUser(ben)).document("mutation { setNickname(nickname: \"Ben-$ben\") { id } }").executeAndVerify()
        api.asUser(superUser()).document("{ findUserInfos(ids: [\"$ben\"]) { nickname } }").execute()
            .path("findUserInfos[0].nickname").entity(String::class.java).isEqualTo("Ben-$ben")
        assertThat(keycloak.requests.filter { it.path.endsWith("/composite") }).isEmpty()
        assertThat(users.userInfos(listOf(ben)).single()!!.realmRoles).containsExactly(GlobalUserRole.COURSE_CREATOR)
    }

    @Test
    fun `refuses lists that are too long, before asking Keycloak`() {
        val user = testUser()
        fun ask(query: String, ids: List<UUID>) = api.asUser(user).document(query).variable("ids", ids.map { it.toString() }).execute()
        val tooMany = List(1001) { user.id }
        listOf(
            "query(\$ids: [UUID!]!) { findPublicUserInfos(ids: \$ids) { id } }",
            "query(\$ids: [UUID!]!) { findUserInfos(ids: \$ids) { id } }",
            "query(\$ids: [UUID]!) { findUsersSettings(usersIds: \$ids) { gamification } }",
        ).forEach { query ->
            ask(query, tooMany).errors().satisfy { assertThat(it.single().message).isEqualTo("At most 1000 users can be requested at once.") }
            ask(query, tooMany.drop(1)).errors().verify()
        }
        assertThat(keycloak.requests.filter { it.path.endsWith("/users") }).isEmpty()
    }

    @Test
    fun `real names are for teachers of the user, super users and the user`() {
        val course = UUID.randomUUID()
        val (student, stranger) = knownUser() to knownUser()
        every { courses.membershipsInCourse(course) } returns listOf(mockk { every { userId } returns student })
        val document = "{ findUserInfos(ids: [\"$student\", \"$stranger\"]) { firstName realmRoles } }"

        assertThat(api.asUser(userInCourse(course)).document(document).execute().errorName()).isEqualTo("MissingGlobalPermissionsException")
        api.asUser(userInCourse(course, UserRoleInCourse.TUTOR)).document(document).execute()
            .path("findUserInfos[0].firstName").entity(String::class.java).isEqualTo("First")
            .path("findUserInfos[0].realmRoles").entityList(String::class.java).hasSize(0)
            .path("findUserInfos[1]").valueIsNull()
        api.asUser(superUser()).document(document).execute().path("findUserInfos[1].firstName").entity(String::class.java).isEqualTo("First")
            .path("findUserInfos[1].realmRoles").entityList(String::class.java).containsExactly("COURSE_CREATOR")
        api.asUser(testUser(student)).document("{ findUserInfos(ids: [\"$student\"]) { firstName } }").execute()
            .path("findUserInfos[0].firstName").entity(String::class.java).isEqualTo("Test")
    }

    @Test
    fun `whoever adds somebody to a course learns no name until the person opens it`() {
        val (mine, other) = UUID.randomUUID() to UUID.randomUUID()
        val (byAddress, byId, opened) = Triple(knownUser(), knownUser(), knownUser())
        listOf(byAddress, byId, opened).forEach { memberships += CourseMembership(it, mine, UserRoleInCourse.STUDENT, mockk()) }
        every { courses.notYetOpenedBy(mine) } returns mapOf(byAddress to "anna@example.org", byId to "$byId")
        setNickname(testUser(byId), "Dino-$byId").path("setNickname.id").hasValue()
        fun names(user: LoggedInUser) = api.asUser(user).document("{ findUserInfos(ids: [\"$byAddress\", \"$byId\", \"$opened\"]) { userName firstName lastName } }")
            .execute().path("findUserInfos[*]").entityList(Map::class.java).get().map { it.values.joinToString(" ").trim() }

        assertThat(names(userInCourse(mine, UserRoleInCourse.ADMINISTRATOR))).containsExactly("anna@example.org", "Dino-$byId", "name-$opened First Last")
        assertThat(names(superUser())).containsExactly("name-$byAddress First Last", "name-$byId First Last", "name-$opened First Last")

        memberships += CourseMembership(byAddress, other, UserRoleInCourse.STUDENT, mockk())
        val both = testUser(UUID.randomUUID(), membership(mine, UserRoleInCourse.TUTOR), membership(other, UserRoleInCourse.TUTOR))
        assertThat(names(both).first()).describedAs("opened another course of the same lecturer").isEqualTo("name-$byAddress First Last")
    }

    @Test
    fun `names of deleted users are not remembered`() {
        val user = userWithData()
        users.publicUserInfos(listOf(user))
        jdbc.update("update \"user\".account set deleted_at = now() where id = ?", user) // by another replica, so nothing is forgotten here
        assertThat(users.publicUserInfos(listOf(user))).containsExactly(null)
        assertThat(users.userInfos(listOf(user))).containsExactly(null)
    }

    @Test
    fun `types of other modules get their user with one request`() {
        val ids = List(3) { knownUser() }
        val gradings = ids.map { Grading(assessmentId = UUID.randomUUID(), studentId = it) } + Grading(UUID.randomUUID(), UUID.randomUUID())
        val students = controller.studentOfGrading(gradings)
        assertThat(gradings.map { students[it]?.id }).containsExactly(ids[0], ids[1], ids[2], null)
        assertThat(keycloak.requests.count { it.path.endsWith("/users") }).isEqualTo(1)

        val membership = CourseMembership(ids[0], UUID.randomUUID(), UserRoleInCourse.STUDENT, mockk())
        assertThat(controller.userOfMembership(listOf(membership)).getValue(membership).userName).isEqualTo("name-${ids[0]}")
    }

    // --- settings ---

    @Test
    fun `settings follow the defaults of the installation until the user chooses`() {
        val user = testUser()
        settings.set(DEFAULT_LECTURE_NOTIFICATIONS.key, false, null)
        try {
            api.asUser(user).document("{ findUserSettings { gamification notification { gamification lecture } } }").execute()
                .path("findUserSettings.gamification").entity(String::class.java).isEqualTo("ADAPTIVE_GAMIFICATION_ENABLED")
                .path("findUserSettings.notification.gamification").entity(Boolean::class.java).isEqualTo(true)
                .path("findUserSettings.notification.lecture").entity(Boolean::class.java).isEqualTo(false)
            api.asUser(user).document(
                "mutation { updateSettings(userId: \"${user.id}\", input: {gamification: ALL_GAMIFICATION_DISABLED, notification: {lecture: true}}) { gamification } }",
            ).executeAndVerify()
        } finally {
            settings.reset(DEFAULT_LECTURE_NOTIFICATIONS.key, null)
        }
        val (chosen, other) = users.settings(listOf(user.id, UUID.randomUUID()))
        assertThat(chosen.gamification).isEqualTo(Gamification.ALL_GAMIFICATION_DISABLED)
        assertThat(chosen.notification!!.gamification).isTrue()
        assertThat(other.gamification).isEqualTo(Gamification.ADAPTIVE_GAMIFICATION_ENABLED)

        api.asUser(user).document("mutation { defaultSettings(userId: \"${user.id}\") { gamification } }").execute()
            .path("defaultSettings.gamification").entity(String::class.java).isEqualTo("ADAPTIVE_GAMIFICATION_ENABLED")
        assertThat(users.settings(listOf(user.id)).single()).isEqualTo(other)
    }

    @Test
    fun `settings have one entry for each requested user, in order`() {
        val (off, plain) = UUID.randomUUID() to UUID.randomUUID()
        api.asUser(testUser(off)).document("mutation { updateSettings(userId: \"$off\", input: {gamification: ALL_GAMIFICATION_DISABLED}) { gamification } }").executeAndVerify()
        api.asUser(testUser(plain)).document("mutation { updateSettings(userId: \"$plain\", input: {gamification: GAMIFICATION_ENABLED}) { gamification } }").executeAndVerify()

        assertThat(users.settings(listOf(plain, UUID.randomUUID(), off, plain, UUID.randomUUID())).map { it.gamification }).containsExactly(
            Gamification.GAMIFICATION_ENABLED, Gamification.ADAPTIVE_GAMIFICATION_ENABLED, Gamification.ALL_GAMIFICATION_DISABLED,
            Gamification.GAMIFICATION_ENABLED, Gamification.ADAPTIVE_GAMIFICATION_ENABLED,
        )
        assertThat(users.settings(emptyList())).isEmpty()
    }

    @Test
    fun `nobody reads or changes the settings of others`() {
        val other = UUID.randomUUID()
        listOf(
            "{ findUserSettings(userId: \"$other\") { gamification } }",
            "{ findUsersSettings(usersIds: [\"$other\"]) { gamification } }",
            "mutation { updateSettings(userId: \"$other\", input: {gamification: GAMIFICATION_ENABLED}) { gamification } }",
            "mutation { defaultSettings(userId: \"$other\") { gamification } }",
        ).forEach {
            assertThat(api.asUser(testUser()).document(it).execute().errorName()).isEqualTo("MissingGlobalPermissionsException")
            api.asUser(superUser()).document(it).executeAndVerify()
        }
    }

    // --- deleting users ---

    private fun rows(id: UUID) = listOf("account", "nickname", "preferences").map {
        jdbc.queryForObject("select count(*) from \"user\".$it where id = ?", Int::class.java, id)
    }

    private fun deletionsOf(id: UUID) = published.of<UserDataDeletionEvent>().count { it == UserDataDeletionEvent(id, null) }

    private fun userWithData() = knownUser().also { id ->
        users.nickname(id)
        api.asUser(testUser(id)).document("mutation { setNickname(nickname: \"N-$id\") { id } defaultSettings(userId: \"$id\") { gamification } }").executeAndVerify()
        api.asUser(testUser(id)).document("mutation { updateSettings(userId: \"$id\", input: {gamification: GAMIFICATION_ENABLED}) { gamification } }").executeAndVerify()
    }

    private fun delete(id: UUID) = api.asUser(superUser()).document("mutation { deleteUser(userId: \"$id\") { accountDeleted } }").execute()

    private fun GraphQlTester.Response.errorCode() = run {
        var code: Any? = null
        errors().satisfy { code = it.single().extensions["code"] }
        code
    }

    private fun aDayLater() {
        jdbc.update("update \"user\".account set deleted_at = deleted_at - interval '25 hours'")
        jobs.finishDeletions()
    }

    @Test
    fun `a super user deletes somebody with data and account`() {
        val (user, other) = userWithData() to userWithData()
        assertThat(rows(user)).containsExactly(1, 1, 1)
        delete(user).path("deleteUser.accountDeleted").entity(Boolean::class.java).isEqualTo(true)

        assertThat(rows(user)).containsExactly(1, 0, 0)
        assertThat(rows(other)).containsExactly(1, 1, 1)
        assertThat(known).doesNotContain(user).contains(other)
        assertThat(users.publicUserInfos(listOf(user))).containsExactly(null)
        assertThatThrownBy { users.nickname(user) }.isInstanceOf(AccountDeletedException::class.java)
        delete(user).path("deleteUser.accountDeleted").entity(Boolean::class.java).isEqualTo(true)
        assertThat(deletionsOf(user)).isEqualTo(1)

        jobs.finishDeletions()
        assertThat(rows(user)).containsExactly(1, 0, 0)
        aDayLater()
        assertThat(rows(user)).containsExactly(0, 0, 0)
        assertThat(deletionsOf(user)).isEqualTo(2)
        assertThat(deletionsOf(other)).isZero()
    }

    @Test
    fun `a deletion is finished once Keycloak answers again`() {
        val user = userWithData()
        val working = keycloak.handler
        keycloak.handler = { if (it.method == "DELETE") Answer(503) else working(it) }
        delete(user).path("deleteUser.accountDeleted").entity(Boolean::class.java).isEqualTo(true)
        aDayLater()
        assertThat(rows(user)).describedAs("still refused").containsExactly(1, 0, 0)
        assertThat(known).contains(user)

        keycloak.handler = working
        jobs.finishDeletions()
        assertThat(known).doesNotContain(user)
        jobs.finishDeletions()
        assertThat(rows(user)).containsExactly(0, 0, 0)
    }

    @Test
    fun `an account that Keycloak does not let us delete may sign in anew after a day`() {
        val user = userWithData()
        val working = keycloak.handler
        keycloak.handler = { if (it.method == "DELETE") Answer(403) else working(it) }
        delete(user).path("deleteUser.accountDeleted").entity(Boolean::class.java).isEqualTo(false)
        assertThatThrownBy { users.nickname(user) }.isInstanceOf(AccountDeletedException::class.java)
        aDayLater()
        assertThat(users.nickname(user)).isEmpty()
        assertThat(rows(user)).containsExactly(1, 0, 0)
    }

    @Test
    fun `nobody deletes themselves by accident, or somebody unknown`() {
        val admin = superUser()
        assertThat(api.asUser(admin).document("mutation { deleteUser(userId: \"${admin.id}\") { accountDeleted } }").execute().errorCode()).isEqualTo("OWN_ACCOUNT")
        assertThat(delete(UUID.randomUUID()).errorCode()).isEqualTo("NOT_FOUND")
        assertThat(delete(DELETED_USER).errorCode()).isEqualTo("NOT_FOUND")
        assertThat(api.asUser(testUser()).document("mutation { deleteUser(userId: \"${admin.id}\") { accountDeleted } }").execute().errorName())
            .isEqualTo("MissingGlobalPermissionsException")
    }

    @Test
    fun `users delete themselves if that is allowed and no course is left without an administrator`() {
        val (user, colleague) = userWithData() to userWithData()
        val course = UUID.randomUUID()
        fun administrator(id: UUID) = CourseMembership(id, course, UserRoleInCourse.ADMINISTRATOR, mockk())
        memberships += administrator(user)
        fun deleteMe(user: LoggedInUser) = api.asUser(user).document("mutation { deleteMyAccount { accountDeleted } }").execute()

        assertThat(deleteMe(testUser(user)).errorCode()).isEqualTo("FEATURE_DISABLED")
        settings.set(SELF_DELETION.key, true, null)
        try {
            assertThat(deleteMe(superUser()).errorCode()).isEqualTo("LAST_SUPER_USER")
            assertThat(deleteMe(testUser(user)).errorCode()).isEqualTo("SOLE_COURSE_ADMINISTRATOR")
            memberships += administrator(colleague)
            deleteMe(testUser(user)).path("deleteMyAccount.accountDeleted").entity(Boolean::class.java).isEqualTo(true)
            assertThat(deleteMe(testUser(colleague)).errorCode()).describedAs("the other one is being deleted").isEqualTo("SOLE_COURSE_ADMINISTRATOR")
        } finally {
            settings.reset(SELF_DELETION.key, null)
        }
        assertThat(rows(user)).containsExactly(1, 0, 0)
    }

    @Test
    fun `super users find accounts, and data without an account`() {
        val (user, gone, course) = Triple(knownUser(), UUID.randomUUID(), UUID.randomUUID())
        listOf(user, gone).forEach { memberships += CourseMembership(it, course, UserRoleInCourse.ADMINISTRATOR, mockk()) }
        fun find(entry: Any) = api.asUser(superUser())
            .document("{ findUserAccount(entry: \"$entry\") { id user { userName } numberOfCourses deletedAt } }").execute()

        find(user).path("findUserAccount.user.userName").entity(String::class.java).isEqualTo("name-$user")
            .path("findUserAccount.numberOfCourses").entity(Int::class.java).isEqualTo(1)
        find(gone).path("findUserAccount.id").entity(UUID::class.java).isEqualTo(gone).path("findUserAccount.user").valueIsNull()
        find(UUID.randomUUID()).path("findUserAccount").valueIsNull()
        find(DELETED_USER).path("findUserAccount").valueIsNull()
        assertThat(api.asUser(testUser()).document("{ findUserAccount(entry: \"$user\") { id } }").execute().errorName())
            .isEqualTo("MissingGlobalPermissionsException")
    }

    @Test
    fun `the deleted user has no name, and nobody asks Keycloak for one`() {
        assertThat(users.publicUserInfos(listOf(DELETED_USER))).containsExactly(null)
        assertThat(keycloak.requests).isEmpty()
    }

    // --- accounts missing in Keycloak ---

    private fun missingSince(id: UUID) = jdbc.queryForList("select missing_since from \"user\".account where id = ?", LocalDate::class.java, id).single()

    @Test
    fun `also knows people who were only added to a course`() {
        val user = UUID.randomUUID()
        events.publish(UserCourseMembershipChangedEvent(user, UUID.randomUUID(), null, UserRoleInCourse.STUDENT))
        await().atMost(Duration.ofSeconds(10)).untilAsserted { assertThat(rows(user)).containsExactly(1, 0, 0) }
        assertThat(jdbc.queryForObject("select last_seen is null from \"user\".account where id = ?", Boolean::class.java, user)).isTrue()
        users.nickname(user)
        assertThat(jdbc.queryForObject("select last_seen from \"user\".account where id = ?", LocalDate::class.java, user)).isEqualTo(LocalDate.now())
    }

    @Test
    fun `deletes the data of an account that has been missing for long enough`() {
        val (user, back, other) = Triple(userWithData(), userWithData(), userWithData())
        known -= listOf(user, back).toSet()
        jobs.deleteMissing()
        assertThat(missingSince(user)).isEqualTo(LocalDate.now())
        assertThat(rows(user)).containsExactly(1, 1, 1)

        known += back
        jdbc.update("update \"user\".account set missing_since = missing_since - 30")
        jobs.deleteMissing()
        assertThat(rows(user)).containsExactly(1, 0, 0)
        assertThat(deletionsOf(user)).isEqualTo(1)
        assertThat(missingSince(back)).isNull()
        assertThat(rows(back)).containsExactly(1, 1, 1)
        assertThat(rows(other)).containsExactly(1, 1, 1)
        assertThat(keycloak.requests.none { it.method == "DELETE" }).isTrue()
    }

    @Test
    fun `an error of Keycloak or a broken directory deletes nothing`() {
        settings.set(MISSING_ACCOUNTS_KEEP_DAYS.key, 0, null)
        try {
            val everybody = List(60) { knownUser().also(users::nickname) }
            fun marked() = jdbc.queryForObject("select count(*) from \"user\".account where missing_since is not null or deleted_at is not null", Int::class.java)
            val working = keycloak.handler
            listOf(Answer(503), Answer(403), Answer(404, """{"error":"Realm not found."}"""), Answer(404)).forEach { answer ->
                keycloak.handler = { if (it.path.endsWith("/token")) working(it) else answer }
                jobs.deleteMissing()
                assertThat(marked()).isZero()
            }

            keycloak.handler = working
            known -= everybody.take(11).toSet()
            jobs.deleteMissing()
            assertThat(marked()).isZero()

            known += everybody[0]
            jobs.deleteMissing()
            assertThat(marked()).isEqualTo(10)
        } finally {
            settings.reset(MISSING_ACCOUNTS_KEEP_DAYS.key, null)
        }
    }

    companion object {
        private val keycloak = StubServer()

        @JvmStatic
        @DynamicPropertySource
        fun addresses(registry: DynamicPropertyRegistry) {
            registry.add("meitrex.keycloak.server-url") { keycloak.url }
            registry.add("meitrex.keycloak.delete-accounts") { true }
        }
    }

    @Test
    fun `mentions, answers and grades are switched one by one`() {
        val user = testUser()
        fun chosen() = users.settings(listOf(user.id)).single().notification!!.let { listOf(it.mention, it.reply, it.grade) }
        fun choose(input: String) = api.asUser(user)
            .document("mutation { updateSettings(userId: \"${user.id}\", input: {notification: {$input}}) { notification { mention reply grade } } }").executeAndVerify()
        assertThat(chosen()).containsExactly(true, true, true)
        settings.set(DEFAULT_REPLY_NOTIFICATIONS.key, false, null)
        try {
            assertThat(chosen()).containsExactly(true, false, true)
            choose("mention: false")
            assertThat(chosen()).containsExactly(false, false, true)
            choose("reply: true, grade: false")
            assertThat(chosen()).containsExactly(false, true, false)
        } finally {
            settings.reset(DEFAULT_REPLY_NOTIFICATIONS.key, null)
        }
    }
}
