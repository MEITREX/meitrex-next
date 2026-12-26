package de.unistuttgart.iste.meitrex.scenario

import graphql.schema.GraphQLArgument
import graphql.schema.GraphQLEnumType
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLInputObjectType
import graphql.schema.GraphQLInterfaceType
import graphql.schema.GraphQLList
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLScalarType
import graphql.schema.GraphQLSchema
import graphql.schema.GraphQLType
import graphql.schema.GraphQLTypeUtil
import graphql.schema.GraphQLUnionType
import tools.jackson.databind.JsonNode

/**
 * Asks every query for every one of [ids], and then for each field below everything that answers. Each field gets a request
 * of its own, because an error in one that cannot be null takes its neighbours with it and would hide what they give away.
 * With [onlyWithId], queries that name none of the ids are left out.
 */
class FieldSweep(
    private val schema: GraphQLSchema,
    private val person: Client,
    private val ids: List<String>,
    private val onlyWithId: Boolean = false,
) {
    /** Fields that answered with a value, as "Type.field", for each query. A list or text that is empty is no value. */
    private val answers = sortedMapOf<String, MutableSet<String>>()

    fun run(): Map<String, Set<String>> {
        for (query in schema.queryType.fieldDefinitions) {
            for (call in callsOf(query)) {
                if (onlyWithId && ids.none { it in call }) continue
                if (values(listOf(call), objectTypes(query.type).firstOrNull(), null).isEmpty()) continue
                answers.getOrPut(query.name) { sortedSetOf() }
                explore(query.name, listOf(call), query.type)
            }
        }
        return answers
    }

    private fun explore(query: String, path: List<String>, type: GraphQLType) {
        for (objectType in objectTypes(type)) for (field in objectType.fieldDefinitions) for (call in callsOf(field)) {
            val name = "${objectType.name}.${field.name}"
            if (name in answers.getValue(query) || values(path, objectType, "$FIELD: $call" to field).isEmpty()) continue
            answers.getValue(query) += name
            if (path.size < MAX_DEPTH) explore(query, path + "... on ${objectType.name} { $call", field.type)
        }
    }

    /** What [field] of the objects at the end of [path] gives, or the objects themselves. */
    private fun values(path: List<String>, type: GraphQLObjectType?, field: Pair<String, GraphQLFieldDefinition>?): List<JsonNode> {
        val selection = when {
            type == null -> ""
            field == null -> " { __typename }"
            else -> " { ... on ${type.name} { ${field.first}${if (objectTypes(field.second.type).isEmpty()) "" else " { __typename }"} } }"
        }
        val document = path.joinToString(" { ", "{ ") + selection + " }".repeat(path.size + path.count { it.startsWith("...") })
        val found = person.send(document)["data"] ?: return emptyList()
        val names = path.map { it.substringAfter("{ ").substringBefore('(').trim() } + listOfNotNull(field?.let { FIELD })
        return names.fold(listOf(found)) { nodes, name -> nodes.flatMap { it[name].flattened() } }
    }

    private fun JsonNode?.flattened(): List<JsonNode> = when {
        this == null || isNull || isString && asString().isEmpty() -> emptyList()
        isArray -> values().flatMap { it.flattened() }
        else -> listOf(this)
    }

    private fun objectTypes(type: GraphQLType): List<GraphQLObjectType> = when (val bare = GraphQLTypeUtil.unwrapAll(type)) {
        is GraphQLObjectType -> listOf(bare)
        is GraphQLInterfaceType -> schema.getImplementations(bare).orEmpty()
        is GraphQLUnionType -> bare.types.map { it as GraphQLObjectType }
        else -> emptyList()
    }

    /** With each id in each place that takes one, and the shortest other values that the schema accepts. */
    private fun callsOf(field: GraphQLFieldDefinition): List<String> {
        val required = field.arguments.filter { GraphQLTypeUtil.isNonNull(it.type) && !it.hasSetDefaultValue() }
        val (forIds, others) = (required + field.arguments.filter { it.takesId }).distinct().partition { it.takesId }
        fun call(values: Map<GraphQLArgument, String>) =
            field.name + if (values.isEmpty()) "" else values.entries.joinToString(prefix = "(", postfix = ")") { (argument, value) -> "${argument.name}: $value" }
        val fixed = others.associateWith { if (it.name == "date") "\"2026-01-01\"" else madeUp(it.type) }
        val withoutOptional = if (forIds.any { it in required }) emptyList() else listOf(call(fixed))
        return withoutOptional + ids.flatMap { id ->
            val all = forIds.associateWith { it.type.of(id) }
            // one id for all is seldom right, so each of the others stays while one changes
            listOf(all) + if (forIds.size < 2) emptyList() else forIds.filter { it in required }.flatMap { one -> ids.map { all + (one to one.type.of(it)) } }
        }.map { call(fixed + it) }.distinct()
    }

    private val GraphQLArgument.takesId get() = (GraphQLTypeUtil.unwrapAll(type) as? GraphQLScalarType)?.name in setOf("UUID", "ID")
    private fun GraphQLType.of(id: String): String = if (GraphQLTypeUtil.isList(GraphQLTypeUtil.unwrapNonNull(this))) "[\"$id\"]" else "\"$id\""

    private companion object {
        const val FIELD = "answer"
        const val MAX_DEPTH = 6
    }
}

/** The shortest value that the schema accepts. */
fun madeUp(type: GraphQLType): String = when (type) {
    is GraphQLNonNull -> madeUp(type.wrappedType)
    is GraphQLList -> madeUp(type.wrappedType).let { "[$it, $it]" }
    is GraphQLEnumType -> type.values.first().name
    is GraphQLInputObjectType -> type.fieldDefinitions.filter { it.type is GraphQLNonNull && !it.hasSetDefaultValue() }
        .joinToString(prefix = "{", postfix = "}") { "${it.name}: ${madeUp(it.type)}" }
    else -> when ((type as GraphQLScalarType).name) {
        "UUID" -> "\"${java.util.UUID.randomUUID()}\""
        "Int", "Float" -> "1"
        "Boolean" -> "true"
        "DateTime" -> "\"${daysFromNow(60)}\""
        else -> "\"x\""
    }
}
