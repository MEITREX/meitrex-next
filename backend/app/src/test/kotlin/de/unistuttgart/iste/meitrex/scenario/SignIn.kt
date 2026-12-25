package de.unistuttgart.iste.meitrex.scenario

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class Person(val id: UUID, val userName: String, val roles: List<String>) {
    private val family = UUID.randomUUID().toString().take(8)
    val firstName = "First$family"
    val lastName = "Last$family"
    val email = "mail.$family@example.org"
}

/** Stands in for Keycloak: signs tokens, publishes the key and answers what the user module asks the admin API. */
object SignIn {
    private val key = RSAKeyGenerator(2048).keyID("test").generate()
    private val people = ConcurrentHashMap<UUID, Person>()
    private val serviceToken = UUID.randomUUID().toString()
    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
        executor = Executors.newVirtualThreadPerTaskExecutor()
        createContext("/") { it.answer() }
        start()
    }

    val address = "http://localhost:${server.address.port}"
    val issuer = "$address/realms/meitrex"

    fun person(userName: String, vararg roles: String) =
        Person(UUID.randomUUID(), "$userName-${UUID.randomUUID().toString().take(8)}", roles.toList()).also { people[it.id] = it }

    fun exists(person: Person) = people.containsKey(person.id)

    fun token(person: Person, issuer: String = this.issuer, validFor: Duration = Duration.ofHours(1)): String {
        val now = Instant.now()
        val claims = JWTClaimsSet.Builder()
            .issuer(issuer).subject(person.id.toString()).issueTime(Date.from(now.minusSeconds(3600))).expirationTime(Date.from(now + validFor))
            .claim("azp", "frontend").claim("typ", "Bearer")
            .claim("preferred_username", person.userName).claim("given_name", person.firstName)
            .claim("family_name", person.lastName).claim("email", person.email)
            .claim("realm_access", mapOf("roles" to person.roles))
            .build()
        return SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(), claims).apply { sign(RSASSASigner(key)) }.serialize()
    }

    private fun HttpExchange.answer() = use {
        val path = requestURI.path
        val admin = path.startsWith("/admin/")
        val body: Any? = when {
            admin && requestHeaders.getFirst("Authorization") != "Bearer $serviceToken" -> return@use sendResponseHeaders(401, -1)
            path == "/realms/meitrex/protocol/openid-connect/certs" -> JWKSet(key.toPublicJWK()).toJSONObject()
            path == "/realms/meitrex/protocol/openid-connect/token" -> mapOf("access_token" to serviceToken, "expires_in" to 300)
            path == "/admin/realms/meitrex/users" -> {
                val query = requestURI.query
                val found = if ("search=id:" in query) query.substringAfter("search=id:").split(' ').map { people[UUID.fromString(it)] } else {
                    people.values.filter { it.userName.equals(query.substringAfter("username=", ""), true) || it.email.equals(query.substringAfter("email=", ""), true) }
                }
                found.mapNotNull { it?.toJson() }
            }
            requestMethod == "DELETE" -> {
                people.remove(person(path)?.id ?: return@use sendResponseHeaders(404, -1))
                return@use sendResponseHeaders(204, -1)
            }
            path.endsWith("/role-mappings/realm/composite") -> person(path)?.roles?.map { mapOf("name" to it) }
            path.startsWith("/admin/realms/meitrex/users/") -> person(path)?.toJson()
            else -> null
        }
        if (body == null) return@use sendResponseHeaders(404, -1)
        val bytes = json.writeValueAsBytes(body)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(200, bytes.size.toLong())
        responseBody.write(bytes)
    }

    private fun person(path: String) = people[UUID.fromString(path.removePrefix("/admin/realms/meitrex/users/").substringBefore('/'))]

    private fun Person.toJson() = mapOf("id" to id, "username" to userName, "firstName" to firstName, "lastName" to lastName, "email" to email, "emailVerified" to true)
}
