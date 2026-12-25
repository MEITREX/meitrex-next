package de.unistuttgart.iste.meitrex.platform.util

import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

private const val MEDIA_RECORD = "mediaRecord"
private val json = JsonMapper.shared()

/** Ids of the media records embedded in SlateJS documents, given as in [plainText], in lists of them, or in JSON that contains them. */
fun embeddedMediaRecords(richText: Any?): Set<UUID> = buildSet { collect(richText) }

private fun MutableSet<UUID>.collect(node: Any?) {
    when (node) {
        is Iterable<*> -> node.forEach(::collect)
        is Map<*, *> -> {
            if (node["type"] == MEDIA_RECORD) toUuid(node["id"])?.let(::add)
            node.values.forEach(::collect)
        }
        is String -> if (MEDIA_RECORD in node) collect(parsed(node))
    }
}

private fun parsed(text: String): Any? = try {
    json.readValue(text, Any::class.java)
} catch (_: JacksonException) {
    null
}

private fun toUuid(id: Any?): UUID? = try {
    UUID.fromString(id as? String ?: return null)
} catch (_: IllegalArgumentException) {
    null
}
