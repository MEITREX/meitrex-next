package de.unistuttgart.iste.meitrex.platform.security

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.AuthorizationFilter
import org.springframework.util.unit.DataSize
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import java.time.Duration

@ConfigurationProperties("meitrex.web")
data class WebProperties(
    /** Address users open in the browser, without a trailing slash. */
    val publicUrl: String = "http://localhost:3005",
    /** Further origins that may call the API, for a frontend served from another host. */
    val allowedOrigins: List<String> = emptyList(),
    /** Keycloak clients whose tokens are accepted. Other systems may share the realm, so there is no value for "all". */
    val allowedClients: List<String> = listOf("frontend"),
    /** Largest body of a request to the API. Pushes with git and the results of builds have limits of their own. */
    val maxRequestSize: DataSize = DataSize.ofMegabytes(1),
    /** Requests of one user that are worked on at the same time. Further ones wait. */
    val maxParallelRequests: Int = 6,
    /** Requests of one user that are worked on or wait. More are refused. Waiting costs little; many tabs that open at once stay far below this. */
    val maxWaitingRequests: Int = 300,
    /** After this time a request that waits is refused. */
    val maxWait: Duration = Duration.ofSeconds(30),
    /** WebSocket connections of one user to one replica; the application opens one per tab. */
    val maxConnectionsPerUser: Int = 50,
    /** Subscriptions over one connection, that is, of one tab. Our pages have fewer than ten. */
    val maxSubscriptionsPerConnection: Int = 50,
    /** An SQL statement that a request of a user waits for is stopped after this time. Background jobs have no limit. */
    val statementTimeout: Duration = Duration.ofSeconds(30),
) {
    init {
        require(allowedClients.any { it.isNotBlank() }) {
            "meitrex.web.allowed-clients is empty: name the Keycloak client of the web application, for example MEITREX_OIDC_CLIENTS=frontend"
        }
    }

    /** All addresses from which browsers may call the API. */
    val origins: List<String> get() = listOf(publicUrl) + allowedOrigins
}

/**
 * Default rules. A module with endpoints that authenticate in another way (git over HTTP, build agents) adds its own
 * `SecurityFilterChain` with a `securityMatcher` and a lower `@Order` than this one.
 */
@Configuration
class SecurityConfiguration(private val web: WebProperties, private val turns: Turns) {
    @Bean
    @Order(100)
    fun apiSecurity(http: HttpSecurity): SecurityFilterChain {
        http {
            csrf { disable() } // no cookies: every call carries a bearer token
            cors { configurationSource = corsSource() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            authorizeHttpRequests {
                authorize(HttpMethod.OPTIONS, "/**", permitAll)
                authorize("/actuator/health/**", permitAll)
                authorize("/actuator/prometheus", permitAll) // not exposed by the ingress
                authorize("/graphql-ws", permitAll) // authenticated in connection_init, see CurrentUserInterceptor
                authorize(anyRequest, authenticated)
            }
            oauth2ResourceServer { jwt { } }
            addFilterAfter<AuthorizationFilter>(RequestLimits(web, turns))
        }
        return http.build()
    }

    @Bean
    fun allowedClientValidator() = OAuth2TokenValidator<Jwt> { token ->
        val problem = when {
            token.getClaimAsString("azp") !in web.allowedClients -> "The token was issued for another client"
            // Keycloak signs ID tokens with the same key; they are for the application, not for the API
            token.getClaimAsString("typ") == "ID" -> "This is not an access token"
            else -> return@OAuth2TokenValidator OAuth2TokenValidatorResult.success()
        }
        OAuth2TokenValidatorResult.failure(OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, problem, null))
    }

    private fun corsSource() = UrlBasedCorsConfigurationSource().apply {
        registerCorsConfiguration(
            "/**",
            CorsConfiguration().apply {
                allowedOrigins = web.origins
                allowedMethods = listOf("GET", "POST", "OPTIONS")
                allowedHeaders = listOf("Authorization", "Content-Type")
            },
        )
    }
}
