package de.unistuttgart.iste.meitrex.ai.ingestion

/** Cuts text into pieces that are small enough to be compared with a question. Each starts with a line that names its origin. */
object Chunker {
    private const val MAX_LENGTH = 1500
    private val SENTENCE_END = Regex("(?<=[.!?:])\\s+|\\n+")

    fun split(text: String, label: String): List<String> {
        val pieces = mutableListOf<String>()
        var current = StringBuilder()
        var last = ""
        sentences(text).forEach { sentence ->
            if (current.isNotEmpty() && current.length + sentence.length > MAX_LENGTH) {
                pieces += current.toString()
                // one sentence of overlap keeps a thought together that crosses the border
                current = StringBuilder(if (last.length < MAX_LENGTH / 4) "$last " else "")
            }
            current.append(sentence).append(' ')
            last = sentence
        }
        if (current.isNotBlank()) pieces += current.toString()
        return pieces.map { "$label\n${it.trim()}" }
    }

    fun sentences(text: String): List<String> = text.split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { it.chunked(MAX_LENGTH) }
}
