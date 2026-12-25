package de.unistuttgart.iste.meitrex.platform.graphql

import graphql.ExecutionResult
import graphql.execution.AbortExecutionException
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters
import graphql.language.OperationDefinition.Operation
import org.springframework.stereotype.Component

/** In the GraphQL context: whether the request came over the WebSocket. */
const val OVER_WEB_SOCKET = "overWebSocket"

/**
 * Subscriptions run over the WebSocket and everything else over HTTP. Spring would also accept subscriptions as
 * server-sent events, which nobody ends when the token expires, and queries over the WebSocket, where the limits of
 * `RequestLimits` do not apply.
 */
@Component
class OneTransportPerOperation : SimplePerformantInstrumentation() {
    override fun beginExecuteOperation(
        parameters: InstrumentationExecuteOperationParameters,
        state: InstrumentationState?,
    ): InstrumentationContext<ExecutionResult>? {
        val context = parameters.executionContext
        val overWebSocket: Boolean = context.graphQLContext[OVER_WEB_SOCKET] ?: return null
        val isSubscription = context.operationDefinition.operation == Operation.SUBSCRIPTION
        if (isSubscription && !overWebSocket) throw AbortExecutionException("Subscriptions need the WebSocket at /graphql-ws.")
        if (!isSubscription && overWebSocket) throw AbortExecutionException("Send queries and mutations with HTTP POST to /graphql.")
        return null
    }
}
