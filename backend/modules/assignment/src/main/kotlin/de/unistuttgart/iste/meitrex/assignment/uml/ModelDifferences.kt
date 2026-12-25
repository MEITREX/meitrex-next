package de.unistuttgart.iste.meitrex.assignment.uml

import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

private val WORD = Regex("[\\p{L}\\p{N}_]{2,}")
private const val MAX_WORDS = 10

/**
 * Looks for words in the semantic model that the diagram code does not contain; null if there are none. Unlike a language
 * model it cannot be talked out of its finding, but it only sees invented names, not wrong relations.
 */
fun modelDifferences(diagram: UmlDiagramCode, json: JsonMapper): String? {
    val model = diagram.semanticModel?.ifBlank { null } ?: return null
    val texts = try {
        json.readTree(model).texts()
    } catch (_: JacksonException) {
        listOf(model)
    }
    val inCode = WORD.findAll(diagram.diagramCode).map { it.value }.toSet()
    val invented = texts.flatMap { text -> WORD.findAll(text).map { it.value } }.distinct().filter { it !in inCode }
    if (invented.isEmpty()) return null
    val more = if (invented.size > MAX_WORDS) " and ${invented.size - MAX_WORDS} more" else ""
    return "The semantic model contains words that the diagram code does not: ${invented.take(MAX_WORDS).joinToString { it.take(50) }}$more."
}

/** All texts except those the editor adds itself: the kind of a relation and the name of something without one. */
private fun JsonNode.texts(): List<String> = when {
    isString -> listOf(asString()).filter { it != "Unknown" }
    isArray -> toList().flatMap { it.texts() }
    else -> properties().filter { (key, _) -> key != "relationshipType" }.flatMap { (_, value) -> value.texts() }
}
