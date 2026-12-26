package de.unistuttgart.iste.meitrex.programming.git

import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.eclipse.jgit.http.server.GitServlet
import org.eclipse.jgit.http.server.resolver.AsIsFileService
import org.eclipse.jgit.transport.resolver.ServiceNotAuthorizedException
import org.slf4j.LoggerFactory
import org.springframework.boot.web.servlet.ServletRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import org.springframework.web.filter.OncePerRequestFilter
import java.util.Base64

private const val ACCESS = "meitrex.git.access"
private const val ROOM = "meitrex.git.room"

/**
 * Git over smart HTTP at `/git/<exercise key>/<slug>.git`. The shape of this server (JGit's servlet behind filters, pushes
 * checked in a pre-receive hook) follows Artemis' local version control, https://github.com/ls1intum/Artemis.
 */
@Configuration
class GitServer(private val properties: ProgrammingProperties, private val storage: GitStorage, private val pushes: PushChecks) {
    @Bean
    @Order(10)
    fun gitSecurity(http: HttpSecurity, tokens: GitTokens, access: GitAccess): SecurityFilterChain {
        http {
            securityMatcher("/git/**")
            csrf { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            authorizeHttpRequests { authorize(anyRequest, permitAll) } // GitAccessFilter lets nothing else through
            addFilterBefore<AnonymousAuthenticationFilter>(GitAccessFilter(properties.enabled, tokens, access, storage, pushes))
        }
        return http.build()
    }

    @Bean
    fun gitServlet() = ServletRegistrationBean(
        GitServlet().apply {
            setAsIsFileService(AsIsFileService.DISABLED)
            setRepositoryResolver { request, _ -> storage.open(request.gitAccess().repository.id) }
            setUploadPackFactory { _, repository ->
                GuardedUploadPack(repository).apply { timeout = properties.git.timeout.toSeconds().toInt() }
            }
            setReceivePackFactory { request, repository ->
                val pack = GuardedReceivePack(repository, properties.git.pushMemoryMb).apply { timeout = properties.git.timeout.toSeconds().toInt() }
                pushes.configure(pack, request.gitAccess(), request.getAttribute(ROOM) as Long)
            }
        },
        "/git/*",
    ).apply { setLoadOnStartup(1) }

    private fun HttpServletRequest.gitAccess() = getAttribute(ACCESS) as? GitDecision.Allowed ?: throw ServiceNotAuthorizedException()
}

/** Decides about every request before JGit sees it, and hands the repository over as a request attribute. */
class GitAccessFilter(
    private val enabled: Boolean,
    private val tokens: GitTokens,
    private val access: GitAccess,
    private val storage: GitStorage,
    private val pushes: PushChecks,
) : OncePerRequestFilter() {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val call = GitCall.of(request).takeIf { enabled } ?: return response.answer(HttpStatus.NOT_FOUND, "Not found.")
        val password = request.password() ?: return response.askForToken("Sign in with a token from MEITREX as the password.")
        val decision = try {
            tokens.verify(password)?.let { access.decide(it, call.exerciseKey, call.slug, call.write) }
        } catch (e: Exception) {
            // as an error page this would become a 401, and git clients then forget their token
            log.error("Could not decide about a git request", e)
            return response.answer(HttpStatus.INTERNAL_SERVER_ERROR, "MEITREX has a problem. Try again later.")
        }
        when (decision) {
            null -> response.askForToken("This token is not valid. Get a new one from the exercise page in MEITREX. The account password does not work here.")
            GitDecision.Hidden -> response.answer(HttpStatus.NOT_FOUND, "Repository not found.")
            is GitDecision.Refused -> response.answer(HttpStatus.FORBIDDEN, decision.reason)
            is GitDecision.Allowed -> {
                request.setAttribute(ACCESS, decision)
                if (call.write) push(decision, request, response) { chain.doFilter(request, response) } else chain.doFilter(request, response)
            }
        }
    }

    private fun push(access: GitDecision.Allowed, request: HttpServletRequest, response: HttpServletResponse, proceed: () -> Unit) {
        fun hasRoom(): Boolean {
            val room = pushes.room(access)
            request.setAttribute(ROOM, room)
            if (room <= 0) response.answer(HttpStatus.FORBIDDEN, "Your repositories take up too much space. Contact your lecturer.")
            return room > 0
        }
        // git asks for the branches first and shows the text of an error only then
        if (request.method == "GET") return if (hasRoom()) proceed() else Unit
        // One push at a time: two at once could both be the last submission that the policy allows, or use the last space.
        val repository = access.repository
        val ids = if (repository.kind == ProgrammingRepositoryKind.STUDENT) setOf(repository.id, access.userId) else setOf(repository.id)
        val done = storage.exclusively(ids) { if (hasRoom()) storage.receive(repository.id, proceed) }
        if (!done) response.answer(HttpStatus.CONFLICT, "Another push is still running.")
    }

    private fun HttpServletRequest.password(): String? {
        val header = getHeader(HttpHeaders.AUTHORIZATION)?.takeIf { it.startsWith("Basic ", ignoreCase = true) } ?: return null
        val decoded = runCatching { String(Base64.getDecoder().decode(header.substring(6).trim())) }.getOrNull() ?: return null
        return decoded.substringAfter(':', "").ifEmpty { null }
    }

    private fun HttpServletResponse.askForToken(message: String) {
        setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"MEITREX git\"")
        answer(HttpStatus.UNAUTHORIZED, message)
    }

    /** Git shows plain text of an error to the user. */
    private fun HttpServletResponse.answer(status: HttpStatus, message: String) {
        this.status = status.value()
        contentType = MediaType.TEXT_PLAIN_VALUE
        characterEncoding = "UTF-8"
        writer.write(message + "\n")
    }
}

/** The four requests of the smart protocol; everything else is refused. */
private class GitCall(val exerciseKey: String, val slug: String, val write: Boolean) {
    companion object {
        private val PATH = Regex("/git/([a-z0-9]{1,40})/([a-z0-9-]{1,80})\\.git/(info/refs|git-upload-pack|git-receive-pack)")

        fun of(request: HttpServletRequest): GitCall? {
            val (key, slug, action) = PATH.matchEntire(request.requestURI.removePrefix(request.contextPath))?.destructured ?: return null
            val service = when (request.method) {
                "GET" -> request.getParameter("service").takeIf { action == "info/refs" }
                "POST" -> action.takeIf { it != "info/refs" }
                else -> null
            }
            return when (service) {
                "git-upload-pack" -> GitCall(key, slug, write = false)
                "git-receive-pack" -> GitCall(key, slug, write = true)
                else -> null
            }
        }
    }
}
