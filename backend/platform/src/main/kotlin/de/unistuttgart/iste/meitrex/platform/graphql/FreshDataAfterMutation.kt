package de.unistuttgart.iste.meitrex.platform.graphql

import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters
import graphql.schema.DataFetcher
import org.springframework.stereotype.Component

/**
 * Data loaders keep what they loaded for the whole request. With several mutations in one request, a later one would
 * answer with data from before its change, so the loaders are emptied before each mutation.
 */
@Component
class FreshDataAfterMutation : SimplePerformantInstrumentation() {
    override fun instrumentDataFetcher(
        dataFetcher: DataFetcher<*>,
        parameters: InstrumentationFieldFetchParameters,
        state: InstrumentationState?,
    ): DataFetcher<*> {
        // "Mutation" and the types for grouped mutations, such as "QuizMutation"
        if (parameters.executionStepInfo.objectType?.name?.endsWith("Mutation") != true) return dataFetcher
        return DataFetcher { environment ->
            environment.dataLoaderRegistry.dataLoaders.forEach { it.clearAll() }
            dataFetcher.get(environment)
        }
    }
}
