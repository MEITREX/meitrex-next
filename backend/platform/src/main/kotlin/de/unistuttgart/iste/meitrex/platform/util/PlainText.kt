package de.unistuttgart.iste.meitrex.platform.util

import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

private val json = JsonMapper.shared()

/** The words of a SlateJS document, given as JSON or as a string holding JSON; any other string is returned as it is. */
fun plainText(richText: Any?): String {
    if (richText !is String) return textOf(richText)
    val document = try {
        json.readValue(richText, Any::class.java)
    } catch (_: JacksonException) {
        null
    }
    return textOf(document).ifBlank { richText.takeUnless { document is List<*> && document.all { it is Map<*, *> } }.orEmpty() }
}

private fun textOf(node: Any?): String = when (node) {
    is List<*> -> node.joinToString(if (node.any(::isText)) "" else "\n", transform = ::textOf)
    is Map<*, *> -> node["text"] as? String ?: textOf(node["children"])
    else -> ""
}

private fun isText(node: Any?) = node is Map<*, *> && node["text"] is String
