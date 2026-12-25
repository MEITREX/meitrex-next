package de.unistuttgart.iste.meitrex.platform.graphql

import graphql.ExecutionInput
import graphql.ExecutionResultImpl
import graphql.GraphqlErrorBuilder
import graphql.execution.ResultNodesInfo
import org.springframework.beans.factory.annotation.Value
import org.springframework.graphql.server.WebGraphQlInterceptor
import org.springframework.graphql.server.WebGraphQlRequest
import org.springframework.graphql.server.WebGraphQlResponse
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono

/**
 * Stops a request whose answer grows beyond [maxNodes] values. The schema has cycles, so a short query can multiply its
 * rows at every level. The limit is far above what the largest page needs.
 */
@Component
class ResponseSizeLimit(@Value("\${meitrex.graphql.max-result-nodes:200000}") private val maxNodes: Int) : WebGraphQlInterceptor {
    override fun intercept(request: WebGraphQlRequest, chain: WebGraphQlInterceptor.Chain): Mono<WebGraphQlResponse> {
        request.configureExecutionInput { _, builder ->
            builder.graphQLContext(mapOf(ResultNodesInfo.MAX_RESULT_NODES to maxNodes)).build()
        }
        return chain.next(request).map { response ->
            val nodes: ResultNodesInfo? = response.executionInput.graphQLContext.get(ResultNodesInfo.RESULT_NODES_INFO)
            if (nodes?.isMaxResultNodesExceeded == true) tooLarge(response.executionInput) else response
        }
    }

    private fun tooLarge(input: ExecutionInput): WebGraphQlResponse {
        val error = GraphqlErrorBuilder.newError()
            .message("The answer would be too large. Ask for less at once.")
            .extensions(mapOf("code" to "RESPONSE_TOO_LARGE"))
            .build()
        return WebGraphQlResponse(DefaultExecutionGraphQlResponse(input, ExecutionResultImpl(error)))
    }
}
