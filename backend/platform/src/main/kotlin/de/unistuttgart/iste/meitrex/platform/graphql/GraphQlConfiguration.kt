package de.unistuttgart.iste.meitrex.platform.graphql

import graphql.analysis.MaxQueryDepthInstrumentation
import graphql.scalars.ExtendedScalars
import graphql.validation.rules.OnValidationErrorStrategy
import graphql.validation.rules.ValidationRules
import graphql.validation.schemawiring.ValidationSchemaWiring
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.graphql.execution.RuntimeWiringConfigurer

@Configuration
class GraphQlConfiguration {
    @Bean
    fun scalarsAndValidation() = RuntimeWiringConfigurer { wiring ->
        val rules = ValidationRules.newValidationRules().onValidationErrorStrategy(OnValidationErrorStrategy.RETURN_NULL).build()
        wiring.directiveWiring(ValidationSchemaWiring(rules))
            .scalar(ExtendedScalars.DateTime)
            .scalar(ExtendedScalars.Date)
            .scalar(ExtendedScalars.Time)
            .scalar(ExtendedScalars.LocalTime)
            .scalar(ExtendedScalars.UUID)
            .scalar(ExtendedScalars.Url)
            .scalar(ExtendedScalars.Json)
    }

    /** The schema has cycles (course, chapter, content, course), so depth must be limited. The deepest query of the frontend needs far less. */
    @Bean
    fun maxQueryDepth() = MaxQueryDepthInstrumentation(25)
}
