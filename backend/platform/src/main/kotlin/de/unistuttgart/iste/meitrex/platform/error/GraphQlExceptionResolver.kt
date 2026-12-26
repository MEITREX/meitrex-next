package de.unistuttgart.iste.meitrex.platform.error

import graphql.ErrorClassification
import graphql.ErrorType
import graphql.GraphQLError
import graphql.schema.DataFetchingEnvironment
import jakarta.validation.ConstraintViolationException
import org.slf4j.LoggerFactory
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter
import org.springframework.graphql.execution.SubscriptionExceptionResolverAdapter
import org.springframework.stereotype.Component
import org.springframework.validation.BindException
import java.sql.SQLException
import java.util.UUID

/** Turns exceptions of queries and mutations into GraphQL errors. */
@Component
class GraphQlExceptionResolver : DataFetcherExceptionResolverAdapter() {
    override fun resolveToSingleError(ex: Throwable, env: DataFetchingEnvironment): GraphQLError =
        describe(ex, env.executionStepInfo.path.toString())
            .path(env.executionStepInfo.path)
            .location(env.field.sourceLocation)
            .build()
}

/** The same for errors in the stream of a subscription, where Spring would only say "Subscription error". */
@Component
class SubscriptionErrorResolver : SubscriptionExceptionResolverAdapter() {
    override fun resolveToSingleError(exception: Throwable): GraphQLError = describe(exception, "subscription").build()
}

private val log = LoggerFactory.getLogger(GraphQlExceptionResolver::class.java)

/** The one place that decides what a client learns. Unexpected errors are logged and reported by a reference only. */
internal fun describe(ex: Throwable, where: String): GraphQLError.Builder<*> {
    val sqlState = generateSequence(ex) { it.cause }.filterIsInstance<SQLException>().firstOrNull()?.sqlState
    // the last three are nothing that we could correct; as errors of ours they would fill the log
    when {
        sqlState == STATEMENT_STOPPED -> return describe(tookTooLong(where, ex), where)
        sqlState == NOT_A_CHARACTER -> return describe(InvalidInputException("The text contains a character that cannot be saved."), where)
        ex is BindException -> return describe(InvalidInputException("A value has the wrong form."), where)
        ex is OptimisticLockingFailureException -> return describe(InvalidInputException("This has just been changed or deleted. Please reload the page."), where)
    }
    // not their parents in Jakarta Persistence and Validation, with which Hibernate reports the names of our classes
    val expected = ex is UserFacingException || ex is ConstraintViolationException
    val extensions = mutableMapOf<String, Any>()
    val message = if (expected) {
        extensions["exception"] = ex.javaClass.simpleName
        (ex as? UserFacingException)?.code?.let { extensions["code"] = it }
        ex.message.orEmpty()
    } else {
        val reference = UUID.randomUUID().toString()
        log.error("Unexpected error {} at {}", reference, where, ex)
        extensions["exception"] = "InternalError"
        extensions["reference"] = reference
        "Something went wrong. Reference: $reference"
    }
    extensions["message"] = message
    return GraphQLError.newError().errorType(classify(ex)).message("%s", message).extensions(extensions)
}

/** SQL state of Postgres for a statement that ran into its timeout. */
private const val STATEMENT_STOPPED = "57014"

/** The same for text with the character 0. */
private const val NOT_A_CHARACTER = "22021"

private fun tookTooLong(where: String, cause: Throwable): LimitReachedException {
    log.warn("Stopped a statement that took too long at {}", where, cause)
    return LimitReachedException("This takes too long. Ask for less at once, or try again later.", "TOOK_TOO_LONG")
}

private fun classify(ex: Throwable): ErrorClassification = when (ex) {
    is ConstraintViolationException, is InvalidInputException, is ResourceAlreadyExistsException -> ErrorType.ValidationError
    is MeitrexNotFoundException -> ErrorType.DataFetchingException
    else -> ErrorType.ExecutionAborted
}
