package de.unistuttgart.iste.meitrex.user

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser.RealmRole
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.generated.dto.UserAttribute
import de.unistuttgart.iste.meitrex.platform.error.UserFacingException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class KeycloakUser(val id: UUID, val userName: String, val firstName: String, val lastName: String)

class Match(val user: KeycloakUser, val foundBy: UserAttribute)

/** Unlike an empty result, this does not say that somebody has no account. */
class UserDirectoryUnavailableException :
    RuntimeException("Users cannot be looked up at the moment. Please try again later."), UserFacingException {
    override val code = "USER_DIRECTORY_UNAVAILABLE"
}

/**
 * Reads users from Keycloak's admin API and remembers them; deletes them if that is allowed. The names it remembers are
 * refreshed after a while, but still used for some time if Keycloak does not answer. Users that do not exist, or that nobody
 * has asked for before Keycloak stopped answering, are missing from the results. Needs a Keycloak that can search for several ids at once, as version 26 can.
 */
@Component
class KeycloakClient(private val properties: KeycloakProperties) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val http = httpClient().baseUrl(properties.serverUrl).build()
    private val users: Cache<UUID, Cached> =
        Caffeine.newBuilder().maximumSize(MAX_REMEMBERED).expireAfterWrite(properties.cacheFor + properties.keepFor).build()
    private val roles: Cache<UUID, Set<RealmRole>> =
        Caffeine.newBuilder().maximumSize(MAX_REMEMBERED).expireAfterWrite(properties.cacheFor).build()

    /** Ids nobody has. Kept apart, so that made-up ids cannot push out users. */
    private val unknown: Cache<UUID, Unit> = Caffeine.newBuilder().maximumSize(MAX_REMEMBERED).expireAfterWrite(properties.cacheFor).build()

    @Volatile
    private var token: Token? = null

    fun users(ids: Collection<UUID>): Map<UUID, KeycloakUser> {
        val outdated = (ids.toSet() - DELETED_USER).filter { users.getIfPresent(it)?.isFresh() != true && unknown.getIfPresent(it) == null }
        try {
            outdated.chunked(BATCH_SIZE).forEach { batch ->
                val found = fetch(batch)
                val missing = batch - found.keys
                users.invalidateAll(missing) // deleted meanwhile
                unknown.putAll(missing.associateWith { })
                users.putAll(found.mapValues { Cached(it.value) })
            }
        } catch (e: RestClientException) {
            log.error("Cannot read users from Keycloak, using what is known: {}", e.message)
        }
        return users.getAllPresent(ids.toSet()).mapValues { it.value.value }
    }

    /**
     * Includes roles the user has through groups or other roles. Empty if Keycloak does not answer: unlike names, roles open
     * doors, and one that was taken away must not come back.
     */
    fun roles(id: UUID): Set<RealmRole> = roles.getIfPresent(id) ?: try {
        val names = get("/admin/realms/{realm}/users/{id}/role-mappings/realm/composite", properties.realm, id)
            ?.values()?.map { it.path("name").asString("") }.orEmpty()
        RealmRole.entries.filter { it.keycloakRoleName in names }.toSet().also { roles.put(id, it) }
    } catch (e: RestClientException) {
        log.error("Cannot read roles from Keycloak, so nobody counts as super user where the token does not say it: {}", e.message)
        emptySet()
    }

    /**
     * Users whose user name, e-mail address or id is exactly an entry, ignoring case, by that entry. An entry with "@" is an
     * e-mail address and never a user name, which people can choose. Addresses count if Keycloak says that they are
     * verified, or in any case with [alsoUnconfirmed]. Does not rely on what is remembered.
     */
    fun find(entries: Collection<String>, alsoUnconfirmed: Boolean = false): Map<String, Match> {
        val (ids, names) = entries.distinct().partition { it.matches(UUID_FORMAT) }
        val found = asking {
            accessToken() // before the parallel requests, which would each get one
            val byId = (ids.map(UUID::fromString).toSet() - DELETED_USER).chunked(BATCH_SIZE).map(::fetch).fold(emptyMap<UUID, KeycloakUser>()) { all, some -> all + some }
            // Keycloak takes only one name for each request
            val byName = names.filter { it.length <= MAX_NAME && it.none(Char::isISOControl) }.inParallel { it to if ('@' in it) byAddress(it, alsoUnconfirmed) else byUserName(it) }
            ids.map { id -> id to byId[UUID.fromString(id)]?.let { Match(it, UserAttribute.ID) } } + byName
        }
        return found.mapNotNull { (entry, match) -> match?.takeUnless { it.user.isServiceAccount }?.let { entry to it } }.toMap().also { result ->
            users.putAll(result.values.associate { it.user.id to Cached(it.user) })
            unknown.invalidateAll(result.values.map { it.user.id })
        }
    }

    /** Whose user name this is, ignoring case. Fails if Keycloak does not answer. */
    fun ownerOfUserName(name: String): UUID? = asking { byUserName(name) }?.user?.id

    private fun <T> asking(question: () -> T): T = try {
        question()
    } catch (e: RestClientException) {
        // without the message, which could contain the names
        log.error("Cannot look up users in Keycloak: {}", (e as? RestClientResponseException)?.statusCode ?: e.mostSpecificCause.javaClass.name)
        throw UserDirectoryUnavailableException()
    }

    /**
     * Those of [ids] of whom Keycloak says that they do not exist. Throws a [RestClientException] whenever it does not say
     * so clearly: a wrong address or realm is answered with 404 as well.
     */
    fun missing(ids: Collection<UUID>): List<UUID> =
        ids.chunked(BATCH_SIZE).flatMap { batch -> (batch - fetch(batch).keys).filterNot(::exists) }

    private fun exists(id: UUID): Boolean = try {
        withToken { http.get().uri(USER, properties.realm, id).bearer(it).retrieve().toBodilessEntity() }
        true
    } catch (e: HttpClientErrorException.NotFound) {
        if (!e.isUnknownUser) throw e
        false
    }

    /**
     * Deletes the account and all its sessions. True if it is gone, false if Keycloak refuses that for good. Throws a
     * [RestClientException] if it may work later.
     */
    fun delete(id: UUID): Boolean = try {
        withToken { http.delete().uri(USER, properties.realm, id).bearer(it).retrieve().toBodilessEntity() }
        true
    } catch (e: HttpClientErrorException) {
        when {
            e.isUnknownUser -> true
            e.statusCode in PASSING_ERRORS -> throw e
            else -> false.also { log.error("Keycloak refuses to delete an account ({}). Does the client have the role manage-users?", e.statusCode) }
        }
    }

    /** Drops what is remembered about the user. */
    fun forget(id: UUID) {
        users.invalidate(id)
        roles.invalidate(id)
    }

    private val HttpClientErrorException.isUnknownUser
        get() = statusCode == HttpStatus.NOT_FOUND && "User not found" in responseBodyAsString

    private val KeycloakUser.isServiceAccount get() = userName.startsWith("service-account-")

    private fun byUserName(name: String) = search("username", name).singleOrNull()?.let { Match(it.toUser(), UserAttribute.USER_NAME) }

    private fun byAddress(address: String, alsoUnconfirmed: Boolean) = search("email", address)
        .filter { alsoUnconfirmed || it.path("emailVerified").asBoolean(false) }
        .singleOrNull()?.let { Match(it.toUser(), UserAttribute.EMAIL_ADDRESS) }

    private fun search(attribute: String, value: String): List<JsonNode> =
        get("/admin/realms/{realm}/users?briefRepresentation=true&exact=true&$attribute={value}", properties.realm, value)
            ?.values().orEmpty().filter { it.path(attribute).asString("").equals(value, ignoreCase = true) }

    /** Gives up on the first failure, so that a long list does not wait for every request to time out. */
    private fun <T, R> List<T>.inParallel(action: (T) -> R): List<R> {
        val end = System.nanoTime() + FIND_TIMEOUT.toNanos()
        val threads = Executors.newFixedThreadPool(PARALLEL_REQUESTS, Thread.ofVirtual().factory())
        try {
            return map { threads.submit(Callable { action(it) }) }.map { it.get(end - System.nanoTime(), TimeUnit.NANOSECONDS) }
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: TimeoutException) {
            throw RestClientException("Keycloak takes too long", e)
        } finally {
            threads.shutdownNow()
        }
    }

    private fun fetch(ids: List<UUID>): Map<UUID, KeycloakUser> {
        val found = if (ids.size == 1) listOfNotNull(get("/admin/realms/{realm}/users/{id}", properties.realm, ids.single())) else {
            get("/admin/realms/{realm}/users?briefRepresentation=true&search={search}", properties.realm, "id:" + ids.joinToString(" "))
                ?.values().orEmpty()
        }
        return found.map { it.toUser() }.associateBy { it.id }
    }

    private fun JsonNode.toUser() = KeycloakUser(
        id = UUID.fromString(path("id").asString()),
        userName = path("username").asString(""),
        firstName = path("firstName").asString(""),
        lastName = path("lastName").asString(""),
    )

    private fun get(path: String, vararg variables: Any): JsonNode? {
        return try {
            withToken { http.get().uri(path, *variables).bearer(it).retrieve().body(JsonNode::class.java) }
        } catch (_: HttpClientErrorException.NotFound) {
            null
        }
    }

    private fun <T> withToken(request: (String) -> T): T = try {
        request(accessToken())
    } catch (_: HttpClientErrorException.Unauthorized) {
        token = null // revoked early, for example because Keycloak was restarted
        request(accessToken())
    }

    private fun RestClient.RequestHeadersSpec<*>.bearer(token: String): RestClient.RequestHeadersSpec<*> = headers { it.setBearerAuth(token) }

    private fun accessToken(): String {
        token?.takeIf { it.usableUntil.isAfter(Instant.now()) }?.let { return it.value }
        val form = LinkedMultiValueMap<String, String>().apply {
            add("grant_type", "client_credentials")
            add("client_id", properties.clientId)
            add("client_secret", properties.clientSecret)
        }
        val answer = http.post().uri("/realms/{realm}/protocol/openid-connect/token", properties.realm)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
            .retrieve().withoutBodyInErrors().body(JsonNode::class.java)!!
        return Token(
            answer.path("access_token").asString(),
            Instant.now().plusSeconds(answer.path("expires_in").asLong(60) - 10),
        ).also { token = it }.value
    }

    private fun Cached.isFresh() = readAt.plus(properties.cacheFor).isAfter(Instant.now())

    private class Cached(val value: KeycloakUser, val readAt: Instant = Instant.now())

    private class Token(val value: String, val usableUntil: Instant)

    private companion object {
        const val MAX_REMEMBERED = 50_000L

        /** Keeps the address of the request below common limits. */
        const val BATCH_SIZE = 50

        const val USER = "/admin/realms/{realm}/users/{id}"

        /** Client errors that do not mean that a request is refused for good. */
        val PASSING_ERRORS = setOf(HttpStatus.UNAUTHORIZED, HttpStatus.NOT_FOUND, HttpStatus.REQUEST_TIMEOUT, HttpStatus.TOO_MANY_REQUESTS)

        const val PARALLEL_REQUESTS = 8
        val FIND_TIMEOUT: Duration = Duration.ofSeconds(25)

        /** Length of the columns in Keycloak. */
        const val MAX_NAME = 255

        /** `UUID.fromString` also accepts shorter texts. */
        val UUID_FORMAT = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
    }
}

/** Answers of the token endpoint must not end up in exception messages, which are logged. */
private fun RestClient.ResponseSpec.withoutBodyInErrors(): RestClient.ResponseSpec =
    onStatus(HttpStatusCode::isError) { _, response -> throw RestClientException("Token endpoint answered ${response.statusCode}") }
