package de.unistuttgart.iste.meitrex.media.upload

/** How many bytes [looksLike] needs. */
const val SIGNATURE_LENGTH = 1024

private val ZIP = listOf("PK\u0003\u0004", "PK\u0005\u0006")

/** Container of the old Office formats, and of new ones that are protected with a password. */
private const val OLE = "\u00D0\u00CF\u0011\u00E0\u00A1\u00B1\u001A\u00E1"

private val SIGNATURES: Map<String, List<String>> = mapOf(
    "png" to listOf("\u0089PNG\r\n\u001A\n"),
    "jpg" to listOf("\u00FF\u00D8\u00FF"),
    "jpeg" to listOf("\u00FF\u00D8\u00FF"),
    "gif" to listOf("GIF87a", "GIF89a"),
    "zip" to ZIP,
    "odt" to ZIP, "odp" to ZIP, "ods" to ZIP,
    "docx" to ZIP + OLE, "pptx" to ZIP + OLE, "xlsx" to ZIP + OLE,
    // Word opens and writes .doc files that are RTF or a renamed .docx
    "doc" to ZIP + OLE + "{\\rtf", "ppt" to ZIP + OLE, "xls" to ZIP + OLE,
)

/** Whether a file that starts with [start] can be one with this [extension]. True for types whose signature we don't know. */
internal fun looksLike(extension: String, start: ByteArray): Boolean {
    val text = String(start, Charsets.ISO_8859_1)
    // readers accept a PDF that begins somewhat later, and some programs write such files
    if (extension == "pdf") return "%PDF-" in text
    return SIGNATURES[extension]?.any { text.startsWith(it) } ?: true
}
