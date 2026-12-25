package de.unistuttgart.iste.meitrex.ai.llm

import com.openai.core.JsonValue
import com.openai.models.ResponseFormatJsonSchema
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** The JSON schema of an answer. Gateways promise to keep to it, but not all do, so answers are checked here again. */
class AnswerSchema(val name: String, val json: String) {
    /** Throws [IllegalArgumentException] with a message the model can use. */
    fun parse(answer: String, mapper: JsonMapper): JsonNode {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        require(start in 0..<end) { "There is no JSON object." }
        val node = try {
            mapper.readTree(answer.substring(start, end + 1))
        } catch (e: JacksonException) {
            throw IllegalArgumentException("The JSON is not well-formed.", e)
        }
        check(node, mapper.readTree(json), "answer")
        return node
    }

    /** The part of JSON Schema that structured outputs support. */
    private fun check(node: JsonNode, schema: JsonNode, path: String) {
        val types = schema.path("type").let { type -> if (type.isArray) type.values().map { it.asString() } else listOf(type.asString("")) }
        val matches = types.any {
            when (it) {
                "object" -> node.isObject
                "array" -> node.isArray
                "string" -> node.isString
                "integer" -> node.isIntegralNumber
                "number" -> node.isNumber
                "boolean" -> node.isBoolean
                "null" -> node.isNull
                else -> true
            }
        }
        require(matches) { "$path must be of type ${types.joinToString(" or ")}." }
        val options = schema.path("enum")
        require(!options.isArray || options.values().any { it == node }) { "$path must be one of $options." }
        if (node.isObject) {
            schema.path("required").forEach { require(node.has(it.asString())) { "$path.${it.asString()} is missing." } }
            schema.path("properties").properties().forEach { (name, part) -> node.get(name)?.let { check(it, part, "$path.$name") } }
        }
        if (node.isArray && schema.has("items")) node.forEachIndexed { index, item -> check(item, schema.get("items"), "$path[$index]") }
    }

    internal fun toResponseFormat(mapper: JsonMapper): ResponseFormatJsonSchema {
        val schema = ResponseFormatJsonSchema.JsonSchema.Schema.builder()
        @Suppress("UNCHECKED_CAST")
        (mapper.readValue(json, Map::class.java) as Map<String, Any?>).forEach { (key, value) -> schema.putAdditionalProperty(key, JsonValue.from(value)) }
        return ResponseFormatJsonSchema.builder().jsonSchema(
            ResponseFormatJsonSchema.JsonSchema.builder().name(name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)).strict(true).schema(schema.build()).build(),
        ).build()
    }
}
