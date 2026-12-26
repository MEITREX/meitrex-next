package de.unistuttgart.iste.meitrex.platform.security

import de.unistuttgart.iste.meitrex.platform.persistence.StatementTimeout
import jakarta.servlet.AsyncEvent
import jakarta.servlet.AsyncListener
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.http.HttpStatus
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.BufferedReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.sql.DataSource

/** Lets a limited number of requests of each user be worked on at the same time, over HTTP and the WebSocket together. Further ones wait. */
@Component
class Turns(private val web: WebProperties) {
    private class Share(parallel: Int) {
        val free = Semaphore(parallel, true)

        @Volatile
        var requests = 0
    }

    private val shares = ConcurrentHashMap<String, Share>()

    /** Returns what ends the turn, or null if the user has asked for too much at once. */
    fun take(user: String): (() -> Unit)? {
        val share = shares.compute(user) { _, present -> (present ?: Share(web.maxParallelRequests)).also { it.requests++ } }!!
        var isWorking = false
        try {
            isWorking = share.requests <= web.maxWaitingRequests && share.free.tryAcquire(web.maxWait.toMillis(), TimeUnit.MILLISECONDS)
        } finally {
            if (!isWorking) leave(user, share)
        }
        if (!isWorking) return null
        val isOver = AtomicBoolean()
        return {
            if (isOver.compareAndSet(false, true)) {
                share.free.release()
                leave(user, share)
            }
        }
    }

    private fun leave(user: String, share: Share) {
        shares.compute(user) { _, _ -> share.takeIf { --it.requests > 0 } }
    }

    companion object {
        const val REFUSAL = "Too many requests at once. Wait a moment and try again."
    }
}

/**
 * What one user may ask of the API at once: the size of a request, because JSON takes many times its length in memory
 * before anybody looks at it; the requests at the same time; and the time of their SQL statements. Part of the API's own
 * filter chain, so it does not concern git and the build agents.
 */
class RequestLimits(private val web: WebProperties, private val turns: Turns) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val user = (SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken)?.name
        when {
            request.contentLengthLong > web.maxRequestSize.toBytes() -> response.refuseSize()
            user == null -> chain.doFilter(request, response) // health and the handshake of the WebSocket, which read no body
            else -> inTurn(user, request, response) { answer(request, response, chain) }
        }
    }

    private fun inTurn(user: String, request: HttpServletRequest, response: HttpServletResponse, action: () -> Unit) {
        val end = turns.take(user) ?: return response.refuse(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS", Turns.REFUSAL)
        try {
            action()
        } finally {
            if (request.isAsyncStarted) request.asyncContext.addListener(WhenComplete(end)) else end()
        }
    }

    private fun answer(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val limit = web.maxRequestSize.toBytes().toInt()
        val isOfUnknownSize = request.contentLengthLong < 0 && request.method !in WITHOUT_BODY
        val body = if (isOfUnknownSize) request.inputStream.readNBytes(limit + 1) else null
        if (body != null && body.size > limit) return response.refuseSize()
        StatementTimeout.applyWhile { chain.doFilter(if (body == null) request else RequestWithBody(request, body), response) }
    }

    private fun HttpServletResponse.refuseSize() = refuse(
        HttpStatus.CONTENT_TOO_LARGE, "REQUEST_TOO_LARGE",
        "This is too much at once: at most ${web.maxRequestSize.toKilobytes()} KB are possible. Shorten the text or save it in parts.",
    )

    /** In the form of a GraphQL error, which the web application shows. */
    private fun HttpServletResponse.refuse(status: HttpStatus, code: String, message: String) {
        this.status = status.value()
        contentType = "application/json"
        characterEncoding = "UTF-8"
        writer.write("""{"errors":[{"message":"$message","extensions":{"code":"$code","message":"$message"}}]}""")
    }

    private companion object {
        val WITHOUT_BODY = setOf("GET", "HEAD", "OPTIONS")
    }
}

@Component
class StatementTimeoutForDataSource(private val web: ObjectProvider<WebProperties>) : BeanPostProcessor {
    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any =
        if (bean is DataSource && bean !is StatementTimeout) StatementTimeout(bean, web.getObject().statementTimeout) else bean
}

private class WhenComplete(private val action: () -> Unit) : AsyncListener {
    override fun onComplete(event: AsyncEvent) = action()
    override fun onTimeout(event: AsyncEvent) = Unit // completed afterwards
    override fun onError(event: AsyncEvent) = Unit
    override fun onStartAsync(event: AsyncEvent) = event.asyncContext.addListener(this) // starting again drops the listeners
}

private class RequestWithBody(request: HttpServletRequest, private val body: ByteArray) : HttpServletRequestWrapper(request) {
    private val stream by lazy {
        object : ServletInputStream() {
            private val content = body.inputStream()
            override fun read() = content.read()
            override fun read(target: ByteArray, offset: Int, length: Int) = content.read(target, offset, length)
            override fun isFinished() = content.available() == 0
            override fun isReady() = true
            override fun setReadListener(listener: ReadListener) = throw UnsupportedOperationException()
        }
    }

    override fun getInputStream(): ServletInputStream = stream
    override fun getReader(): BufferedReader = stream.bufferedReader(charset(characterEncoding ?: "UTF-8"))
    override fun getContentLength() = body.size
    override fun getContentLengthLong() = body.size.toLong()
}
