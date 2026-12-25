package de.unistuttgart.iste.meitrex.programming.build

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import de.unistuttgart.iste.meitrex.programming.json
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.filter.OncePerRequestFilter
import tools.jackson.module.kotlin.readValue
import java.security.MessageDigest
import java.util.UUID

@Configuration
class BuildAgentSecurity(private val properties: ProgrammingProperties) {
    @Bean
    @Order(11)
    fun buildAgentChain(http: HttpSecurity): SecurityFilterChain {
        if (properties.enabled && properties.agentSecret.isBlank()) {
            LoggerFactory.getLogger(javaClass).warn("meitrex.programming.agent-secret is not set: no build agent can sign in")
        }
        val expected = properties.agentSecret.takeIf { properties.enabled && it.isNotBlank() }?.let { "Bearer $it".toByteArray() }
        http {
            securityMatcher("${BuildProtocol.PATH}/**")
            csrf { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            authorizeHttpRequests { authorize(anyRequest, permitAll) } // the filter lets nothing else through
            addFilterBefore<AnonymousAuthenticationFilter>(object : OncePerRequestFilter() {
                override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
                    val given = request.getHeader(HttpHeaders.AUTHORIZATION).orEmpty().toByteArray()
                    if (expected != null && MessageDigest.isEqual(expected, given)) chain.doFilter(request, response)
                    else response.status = HttpStatus.UNAUTHORIZED.value()
                }
            })
        }
        return http.build()
    }
}

/** What build agents call. Not reachable through the ingress. */
@RestController
@RequestMapping(BuildProtocol.PATH)
class BuildAgentController(private val queue: BuildQueue) {
    @PostMapping("/claim")
    fun claim(@RequestBody request: BuildProtocol.ClaimRequest): ResponseEntity<BuildProtocol.Job> =
        queue.claim(request.agentName)?.let { ResponseEntity.ok(it) } ?: ResponseEntity.noContent().build()

    @GetMapping("/jobs/{id}/input")
    fun input(@PathVariable id: UUID, @RequestHeader(BuildProtocol.LEASE_HEADER) lease: String, response: HttpServletResponse) {
        response.contentType = "application/zip"
        queue.writeInput(id, lease, response.outputStream)
    }

    @PostMapping("/jobs/{id}/heartbeat")
    fun heartbeat(
        @PathVariable id: UUID,
        @RequestHeader(BuildProtocol.LEASE_HEADER) lease: String,
        @RequestBody request: BuildProtocol.HeartbeatRequest,
    ) = queue.heartbeat(id, lease, request.phase)

    @PostMapping("/jobs/{id}/result")
    fun result(@PathVariable id: UUID, @RequestHeader(BuildProtocol.LEASE_HEADER) lease: String, request: HttpServletRequest): ResponseEntity<Unit> {
        val body = request.inputStream.readNBytes(BuildProtocol.MAX_RESULT_BYTES + 1)
        if (body.size > BuildProtocol.MAX_RESULT_BYTES) return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build()
        queue.finish(id, lease, json.readValue<BuildProtocol.Result>(body))
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/jobs/{id}/failure")
    fun failure(
        @PathVariable id: UUID,
        @RequestHeader(BuildProtocol.LEASE_HEADER) lease: String,
        @RequestBody failure: BuildProtocol.Failure,
    ): ResponseEntity<Unit> {
        queue.fail(id, lease, failure)
        return ResponseEntity.noContent().build()
    }

    @ExceptionHandler
    fun leaseLost(@Suppress("UNUSED_PARAMETER") exception: LeaseLostException): ResponseEntity<Unit> = ResponseEntity.status(HttpStatus.CONFLICT).build()
}
