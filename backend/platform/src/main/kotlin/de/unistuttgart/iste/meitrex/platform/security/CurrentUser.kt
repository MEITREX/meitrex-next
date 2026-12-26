package de.unistuttgart.iste.meitrex.platform.security

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.platform.error.AccountDeletedException
import de.unistuttgart.iste.meitrex.platform.error.LimitReachedException
import de.unistuttgart.iste.meitrex.platform.error.describe
import de.unistuttgart.iste.meitrex.platform.graphql.OVER_WEB_SOCKET
import de.unistuttgart.iste.meitrex.platform.persistence.StatementTimeout
import graphql.ExecutionResultImpl
import org.reactivestreams.Publisher
import org.springframework.graphql.server.WebGraphQlInterceptor
import org.springframework.graphql.server.WebGraphQlRequest
import org.springframework.graphql.server.WebGraphQlResponse
import org.springframework.graphql.server.WebSocketGraphQlInterceptor
import org.springframework.graphql.server.WebSocketGraphQlRequest
import org.springframework.graphql.server.WebSocketSessionInfo
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Component
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger

const val CURRENT_USER = "currentUser"

/** Turns a verified token into the user with nickname and course memberships. Throws [AccountDeletedException]. */
@Component
class CurrentUserFactory(private val courses: CourseApi, private val users: UserApi) {
    fun fromToken(token: Jwt): LoggedInUser {
        val id = UUID.fromString(token.subject)
        val roles = (token.getClaimAsMap("realm_access")?.get("roles") as? Collection<*>).orEmpty()
        return LoggedInUser(
            id = id,
            userName = token.userName,
            firstName = token.getClaimAsString("given_name").orEmpty(),
            lastName = token.getClaimAsString("family_name").orEmpty(),
            nickname = users.nickname(id, token.userName),
            courseMemberships = memberships(id),
            realmRoles = LoggedInUser.RealmRole.entries.filter { it.keycloakRoleName in roles }.toSet(),
        )
    }

    private fun memberships(userId: UUID): List<LoggedInUser.CourseMembership> {
        val memberships = courses.membershipsOfUser(userId)
        val byId = courses.coursesByIds(memberships.map { it.courseId }.distinct()).associateBy { it.id }
        return memberships.mapNotNull { membership ->
            byId[membership.courseId]?.let { course ->
                LoggedInUser.CourseMembership(course.id, membership.role, course.published, course.startDate, course.endDate)
            }
        }
    }
}

private val Jwt.userName get() = getClaimAsString("preferred_username").orEmpty()

/**
 * Puts the current user into the GraphQL context, for HTTP from the security context and for WebSocket from the token
 * the client sends in `connection_init` as `{"Authorization": "Bearer ..."}`.
 */
@Component
class CurrentUserInterceptor(
    private val userFactory: CurrentUserFactory,
    private val users: UserApi,
    private val jwtDecoder: JwtDecoder,
    private val webSockets: WebSocketSessions,
    private val turns: Turns,
    private val web: WebProperties,
) : WebSocketGraphQlInterceptor, WebGraphQlInterceptor {
    override fun handleConnectionInitialization(
        sessionInfo: WebSocketSessionInfo,
        connectionInitPayload: Map<String, Any>,
    ): Mono<Any> = Mono.fromCallable {
        val header = connectionInitPayload.entries.firstOrNull { it.key.equals("authorization", ignoreCase = true) }?.value as? String
        val token = header?.removePrefix("Bearer ")?.trim() ?: throw BadJwtException("No token in connection_init")
        val jwt = jwtDecoder.decode(token)
        val userId = UUID.fromString(jwt.subject)
        try {
            users.nickname(userId, jwt.userName)
        } catch (e: AccountDeletedException) {
            webSockets.close(sessionInfo.id, ACCOUNT_DELETED)
            throw e
        }
        if (!webSockets.signedIn(sessionInfo.id, userId, jwt.expiresAt ?: throw BadJwtException("The token has no expiry"))) {
            webSockets.close(sessionInfo.id, TOO_MANY_CONNECTIONS)
            throw LimitReachedException("You have MEITREX open too many times. Close some tabs, then reload this page.")
        }
        sessionInfo.attributes[TOKEN] = jwt
        sessionInfo.attributes[SUBSCRIPTIONS] = AtomicInteger()
        emptyMap<String, Any>()
    }

    override fun intercept(request: WebGraphQlRequest, chain: WebGraphQlInterceptor.Chain): Mono<WebGraphQlResponse> {
        val overWebSocket = request is WebSocketGraphQlRequest
        val token = if (overWebSocket) {
            (request.sessionInfo.attributes[TOKEN] as? Jwt)?.takeIf { it.expiresAt?.isAfter(Instant.now()) ?: false }
        } else {
            (SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken)?.token
        } ?: return Mono.error(BadJwtException("Not signed in, or the token has expired"))
        return if (overWebSocket) inTurn(token.subject!!, request) { answer(request, token, chain) } else answer(request, token, chain)
    }

    /** What `RequestLimits` does for HTTP. Lasts until a subscription has started, not until it ends. */
    private fun inTurn(user: String, request: WebGraphQlRequest, answer: () -> Mono<WebGraphQlResponse>) = Mono.deferContextual { context ->
        val end = turns.take(user) ?: return@deferContextual Mono.just(request.refusedWith(LimitReachedException(Turns.REFUSAL, "TOO_MANY_REQUESTS")))
        try {
            lateinit var started: CompletableFuture<WebGraphQlResponse>
            StatementTimeout.applyWhile { started = answer().contextWrite(context).toFuture().thenApply { it!! } } // the resolvers run on this thread
            Mono.fromFuture(started).doFinally { end() }
        } catch (e: Throwable) {
            end()
            throw e
        }
    }

    private fun answer(request: WebGraphQlRequest, token: Jwt, chain: WebGraphQlInterceptor.Chain): Mono<WebGraphQlResponse> {
        val overWebSocket = request is WebSocketGraphQlRequest
        val user = try {
            userFactory.fromToken(token)
        } catch (e: AccountDeletedException) {
            return Mono.just(request.refusedWith(e))
        }
        request.configureExecutionInput { _, builder ->
            builder.graphQLContext(mapOf(CURRENT_USER to user, OVER_WEB_SOCKET to overWebSocket)).build()
        }
        if (!overWebSocket) return chain.next(request)
        val running = (request as WebSocketGraphQlRequest).sessionInfo.attributes[SUBSCRIPTIONS] as AtomicInteger
        if (running.get() >= web.maxSubscriptionsPerConnection) {
            return Mono.just(request.refusedWith(LimitReachedException("This page watches too many things at once. Reload it.")))
        }
        return chain.next(request).map { it.countedIn(running) }
    }

    /** One connection handles its messages one after another, so checking before and counting here is enough. */
    private fun WebGraphQlResponse.countedIn(running: AtomicInteger): WebGraphQlResponse {
        val events = getData<Any>() as? Publisher<*> ?: return this
        return transform { response ->
            response.data(Flux.from(events).doOnSubscribe { running.incrementAndGet() }.doFinally { running.decrementAndGet() })
        }
    }

    private fun WebGraphQlRequest.refusedWith(e: Exception): WebGraphQlResponse {
        val result = ExecutionResultImpl.newExecutionResult().addError(describe(e, "sign-in").build()).build()
        return WebGraphQlResponse(DefaultExecutionGraphQlResponse(toExecutionInput(), result))
    }

    private companion object {
        const val TOKEN = "meitrex.token"
        const val SUBSCRIPTIONS = "meitrex.subscriptions"
    }
}
