package de.unistuttgart.iste.meitrex

import de.unistuttgart.iste.meitrex.scenario.Meitrex
import graphql.schema.FieldCoordinates
import graphql.schema.GraphQLObjectType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.graphql.execution.GraphQlSource
import kotlin.reflect.full.memberProperties

/** Every field of the schema is served, and every controller method and argument belongs to a field. */
class SchemaCoverageTest {
    private val app = Meitrex.shared
    private val report = app.schemaReport

    @Test
    fun `every field has a data fetcher or a property in the class behind its type`() {
        assertThat(report.unmappedFields()).isEmpty()
    }

    @Test
    fun `no controller method or argument is missing in the schema`() {
        assertThat(report.unmappedRegistrations()).isEmpty()
        assertThat(report.unmappedArguments()).isEmpty()
    }

    /** Spring skips types it cannot find a class for, so those are compared with the generated classes here. */
    @Test
    fun `types that Spring cannot inspect are complete as well`() {
        val schema = app.bean<GraphQlSource>().schema()
        val fetchers = schema.codeRegistry
        val missing = report.skippedTypes().map { it.type() }.filterIsInstance<GraphQLObjectType>().flatMap { type ->
            val properties = runCatching { Class.forName("de.unistuttgart.iste.meitrex.generated.dto.${type.name}").kotlin.memberProperties.map { it.name } }
                .getOrDefault(emptyList())
            type.fieldDefinitions.filter { it.name !in properties && !fetchers.hasDataFetcher(FieldCoordinates.coordinates(type, it)) }
                .map { "${type.name}.${it.name}" }
        }
        assertThat(missing).isEmpty()
    }
}
