package de.unistuttgart.iste.meitrex.user

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser.RealmRole
import de.unistuttgart.iste.meitrex.user.StubServer.Answer
import de.unistuttgart.iste.meitrex.generated.dto.UserAttribute
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class KeycloakClientTest {
    private val server = StubServer()
    private val client = KeycloakClient(KeycloakProperties(server.url, "campus", "core", "s&cret="))
    private val anna = UUID.randomUUID()
    private val ben = UUID.randomUUID()

    private fun json(id: UUID, name: String) = """{"id":"$id","username":"$name","firstName":"${name.uppercase()}"}"""

    private fun keycloak(rest: (StubServer.Request) -> Answer) {
        server.handler = {
            if (it.path == "/realms/campus/protocol/openid-connect/token") Answer(200, """{"access_token":"t","expires_in":300}""") else rest(it)
        }
    }

    @Test
    fun `reads many users with one request and remembers them`() {
        keycloak { Answer(200, "[${json(anna, "anna")},${json(ben, "ben")}]") }

        val users = client.users(listOf(anna, ben))
        client.users(listOf(ben, anna))

        assertThat(users.getValue(anna).userName).isEqualTo("anna")
        assertThat(users.getValue(anna).lastName).isEmpty()
        assertThat(users.getValue(ben).firstName).isEqualTo("BEN")
        val (login, search) = server.requests.also { assertThat(it).hasSize(2) }
        assertThat(login.form).containsEntry("client_secret", "s&cret=").containsEntry("grant_type", "client_credentials")
        assertThat(search.path).isEqualTo("/admin/realms/campus/users")
        assertThat(search.query["search"]).isEqualTo("id:$anna $ben")
        assertThat(search.authorization).isEqualTo("Bearer t")
    }

    @Test
    fun `made-up ids cost few requests, and none when they come again`() {
        keycloak { if (it.path.endsWith("/users")) Answer(200, "[]") else Answer(404) }
        val madeUp = List(1000) { UUID.randomUUID() }
        assertThat(client.users(madeUp)).isEmpty()
        assertThat(client.users(listOf(anna))).isEmpty()
        assertThat(server.requests).hasSize(1 + 20 + 1)

        client.users(madeUp + anna)
        assertThat(server.requests).hasSize(22)
    }

    @Test
    fun `an id is not taken for unknown because Keycloak did not answer`() {
        server.handler = { Answer(503) }
        assertThat(client.users(listOf(anna, ben))).isEmpty()
        keycloak { Answer(200, "[${json(anna, "anna")}]") }
        assertThat(client.users(listOf(anna, ben)).keys).containsExactly(anna)
    }

    @Test
    fun `gets a new token when the old one is refused`() {
        var refused = false
        keycloak { if (refused) Answer(200, json(anna, "anna")) else Answer(401).also { refused = true } }
        assertThat(client.users(listOf(anna))).containsKey(anna)
        assertThat(server.requests.count { it.path.endsWith("/token") }).isEqualTo(2)
    }

    @Test
    fun `uses outdated entries only while Keycloak does not answer`() {
        val client = KeycloakClient(KeycloakProperties(server.url, "campus", "core", "s", cacheFor = Duration.ZERO))
        var name = "anna"
        keycloak { if (it.path.endsWith("composite")) Answer(200, """[{"name":"super-user"}]""") else Answer(200, json(anna, name)) }
        client.users(listOf(anna))
        client.roles(anna)
        name = "anne"
        assertThat(client.users(listOf(anna)).getValue(anna).userName).isEqualTo("anne")

        server.handler = { Answer(503) }
        assertThat(client.users(listOf(anna, ben)).mapValues { it.value.userName }).isEqualTo(mapOf(anna to "anne"))
        assertThat(client.roles(anna)).describedAs("may have been taken away").isEmpty()

        keycloak { Answer(404) } // deleted
        assertThat(client.users(listOf(anna))).isEmpty()
        server.handler = { Answer(503) }
        assertThat(client.users(listOf(anna))).isEmpty()
    }

    @Test
    fun `does not use names for ever`() {
        val client = KeycloakClient(KeycloakProperties(server.url, "campus", "core", "s", cacheFor = Duration.ZERO, keepFor = Duration.ZERO))
        keycloak { Answer(200, json(anna, "anna")) }
        client.users(listOf(anna))
        server.handler = { Answer(503) }
        assertThat(client.users(listOf(anna))).isEmpty()
    }

    @Test
    fun `finds nobody while Keycloak is broken and recovers afterwards`() {
        server.handler = { Answer(500) }
        assertThat(client.users(listOf(anna))).isEmpty()
        assertThat(client.roles(anna)).isEmpty()
        keycloak { if (it.path.endsWith("composite")) Answer(200, """[{"name":"super-user"}]""") else Answer(200, json(anna, "anna")) }
        assertThat(client.users(listOf(anna))).containsKey(anna)
        assertThat(client.roles(anna)).containsExactly(RealmRole.SUPER_USER)
    }

    // --- finding users by what somebody typed ---

    private class Account(val id: UUID, val userName: String, val email: String = "$userName@example.org", val confirmed: Boolean = true)

    /** Answers searches by user name and e-mail address with everybody whose value contains the text, to test the client's own check. */
    private fun keycloakWith(vararg accounts: Account) = keycloak { request ->
        fun json(account: Account) = """{"id":"${account.id}","username":"${account.userName}","email":"${account.email}","emailVerified":${account.confirmed}}"""
        val query = request.query
        when {
            !request.path.endsWith("/users") -> accounts.find { request.path.endsWith("/${it.id}") }?.let { Answer(200, json(it)) } ?: Answer(404)
            else -> Answer(200, accounts.filter {
                "search" in query && it.id.toString() in query.getValue("search") ||
                    "username" in query && query.getValue("username").lowercase() in it.userName ||
                    "email" in query && query.getValue("email").lowercase() in it.email
            }.joinToString(",", "[", "]", transform = ::json))
        }
    }

    private fun find(vararg entries: String) = client.find(entries.toList()).mapValues { it.value.user.id }

    @Test
    fun `finds users by name, e-mail address and id, whatever the case`() {
        keycloakWith(Account(anna, "anna"), Account(ben, "st1&x=+%ü", "ben+uni@example.org"))
        assertThat(find("ANNA", "Ben+Uni@Example.org")).isEqualTo(mapOf("ANNA" to anna, "Ben+Uni@Example.org" to ben))
        assertThat(find(anna.toString().uppercase(), ben.toString())).isEqualTo(mapOf(anna.toString().uppercase() to anna, ben.toString() to ben))
        assertThat(find("st1&x=+%ü")).containsValue(ben)
        val searches = server.requests.filter { "username" in it.query || "email" in it.query }
        assertThat(searches).allMatch { it.query["exact"] == "true" && "search" !in it.query }
    }

    @Test
    fun `does not find the accounts of services`() {
        keycloakWith(Account(anna, "service-account-core"))
        assertThat(find("service-account-core", anna.toString())).isEmpty()
    }

    @Test
    fun `does not find users by a part or a pattern of the name`() {
        keycloakWith(Account(anna, "anna"), Account(ben, "annabel"))
        assertThat(find("ann", "annab", "*", "%", "a*", "example.org", "@example.org", "anna@", "1-1-1-1-1", UUID.randomUUID().toString())).isEmpty()
        val before = server.requests.size
        assertThat(find("a".repeat(256), "an\u0000na")).isEmpty()
        assertThat(server.requests).hasSize(before)
    }

    @Test
    fun `an address only finds its confirmed owner, not somebody who has chosen it as user name`() {
        val address = "new.tutor@example.org"
        keycloakWith(Account(anna, address, "anna@example.org"), Account(ben, "ben", address, confirmed = false))
        assertThat(find(address, "ben", "anna@example.org")).isEqualTo(mapOf("ben" to ben, "anna@example.org" to anna))
        assertThat(client.find(listOf(address), alsoUnconfirmed = true).getValue(address).user.id).isEqualTo(ben)
        keycloakWith(Account(anna, address, "anna@example.org"), Account(ben, "ben", address))
        assertThat(find(address)).isEqualTo(mapOf(address to ben))
        assertThat(client.find(listOf(address, "ben", "$anna")).values.map { it.foundBy })
            .containsExactlyInAnyOrder(UserAttribute.EMAIL_ADDRESS, UserAttribute.USER_NAME, UserAttribute.ID)
    }

    @Test
    fun `somebody who signs up after being looked up is found at once`() {
        keycloakWith()
        assertThat(client.users(listOf(anna))).isEmpty()
        keycloakWith(Account(anna, "anna"))
        assertThat(find(anna.toString())).hasSize(1)
        assertThat(client.users(listOf(anna))).containsKey(anna)
    }

    @Test
    fun `does not report people as missing while Keycloak does not answer`() {
        keycloak { Answer(503) }
        listOf(listOf("anna"), listOf(anna.toString()), List(1000) { "student$it" }).forEach { entries ->
            server.requests.clear()
            assertThatThrownBy { client.find(entries) }.isInstanceOf(UserDirectoryUnavailableException::class.java)
            assertThat(server.requests).hasSizeLessThan(200)
        }
    }

    @Test
    fun `finds hundreds of people at once`() {
        val accounts = List(500) { Account(UUID.randomUUID(), "student$it") }
        keycloakWith(*accounts.toTypedArray())
        assertThat(client.find(accounts.map { it.email })).hasSize(500)
        server.requests.clear()
        assertThat(client.find(accounts.map { it.id.toString() })).hasSize(500)
        assertThat(server.requests).hasSize(10)
    }
}
