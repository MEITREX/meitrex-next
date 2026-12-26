package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.ai.ingestion.Chunker

/** One use of a source: [claim] is the sentence in front of the marker. */
data class Marker(val number: Int, val claim: String)

/** Handles the markers `[S3]` and `[S3, S7]` in answers. The idea is from sqa-paper-tool and mpa-corpus-tool (both Apache-2.0). */
object Citations {
    private val MARKER = Regex("""[\[【]\s*S\s?\d{1,3}(?:\s*[,;]\s*S?\s?\d{1,3})*\s*[]】]""")
    private val NUMBER = Regex("""\d{1,3}""")
    private val CODE = Regex("""```.*?(?:```|\z)|`[^`\n]*`""", RegexOption.DOT_MATCHES_ALL)
    private val FIGURE = Regex("""\d+(?:[.,]\d+)*""")
    private val WORD = Regex("""[\p{L}\d]{3,}""")
    private const val MAX_QUOTE = 400

    /** Stands for a removed marker until the space in front of it is gone as well, if punctuation follows. */
    private const val REMOVED = "\u0001"
    private val SPACE_BEFORE_REMOVED = Regex(" *$REMOVED(?=[$REMOVED .,;:!?]*[.,;:!?])")

    /** How far back a claim may begin. */
    private const val MAX_CONTEXT = 2000

    /** More than that no answer needs, and each is compared with its source by a model. */
    private const val MAX_CITATIONS = 40

    class Checked(val text: String, val markers: List<Marker>)

    /** Removes markers whose number is not in [known] and collects the others. Code is left alone. */
    fun check(answer: String, known: Set<Int>): Checked {
        val markers = mutableListOf<Marker>()
        val text = outsideCode(answer) { part, before ->
            MARKER.replace(part) { match ->
                val numbers = NUMBER.findAll(match.value).map { it.value.toInt() }.distinct().filter { it in known }.toList()
                val claim = claimBefore(before.takeLast(MAX_CONTEXT) + part.substring((match.range.first - MAX_CONTEXT).coerceAtLeast(0), match.range.first))
                numbers.forEach { markers += Marker(it, claim) }
                if (numbers.isEmpty()) REMOVED else numbers.joinToString("") { "[S$it]" }
            }
        }
        return Checked(text.replace(SPACE_BEFORE_REMOVED, "").replace(REMOVED, "").trim(), markers.distinct().take(MAX_CITATIONS))
    }

    /** For clients that do not know markers. */
    fun strip(answer: String): String = check(answer, emptySet()).text

    private fun outsideCode(answer: String, change: (part: String, before: String) -> String): String {
        val result = StringBuilder()
        var position = 0
        CODE.findAll(answer).forEach { code ->
            result.append(change(answer.substring(position, code.range.first), answer.substring(0, position))).append(code.value)
            position = code.range.last + 1
        }
        return result.append(change(answer.substring(position), answer.substring(0, position))).toString()
    }

    private fun claimBefore(text: String): String {
        val plain = MARKER.replace(text, "").trimEnd().trimEnd('.', '!', '?', ':')
        val start = Regex("""[.!?]\s|\n""").findAll(plain).lastOrNull()?.range?.last?.plus(1) ?: 0
        return plain.substring(start).trim().trimStart('-', '*', '#', ' ').take(600)
    }

    /** The passage of [source] that fits [claim] best. The model never supplies quotes, so it cannot invent them. */
    fun quote(claim: String, source: String): String {
        val sentences = Chunker.sentences(source).ifEmpty { return "" }
        val wanted = stems(claim)
        val windows = sentences.indices.map { start ->
            var end = start
            var length = sentences[start].length
            while (end + 1 < sentences.size && length + 1 + sentences[end + 1].length <= MAX_QUOTE) {
                end++
                length += 1 + sentences[end].length
            }
            sentences.subList(start, end + 1).joinToString(" ")
        }
        return windows.maxBy { window -> stems(window).count { it in wanted } }.take(MAX_QUOTE)
    }

    /** Whether each figure of the claim occurs in the source, whatever its decimal separator. */
    fun figuresOccur(claim: String, source: String): Boolean {
        fun figures(text: String) = FIGURE.findAll(text).map { it.value.replace(',', '.') }.toSet()
        return figures(source).containsAll(figures(claim))
    }

    private fun stems(text: String) = WORD.findAll(text.lowercase()).map { it.value.take(6) }.toSet()
}
