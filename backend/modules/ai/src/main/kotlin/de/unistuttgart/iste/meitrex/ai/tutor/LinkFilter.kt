package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.platform.security.WebProperties
import org.springframework.stereotype.Component
import java.net.URI
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Takes pictures and links to other places out of what a model writes. A document can make a model put data into an address,
 * and a picture sends it without a click. Links to our own pages and citations stay. In code only the address of a link in
 * Markdown is taken out, because there a program does not make links of the rest.
 *
 * It works on pieces of a stream: what may still become a link is held back until that is decided. However the text is cut, the
 * result is the same.
 */
class LinkFilter internal constructor(private val ownOrigins: Collection<String>, private val isCode: Boolean, private val show: (String) -> Unit) {
    private val text = StringBuilder()
    private var position = 0
    private var fence = 0

    /** The last characters shown. After a [isAfterGap] gap, what comes next must not make a new address or link with them. */
    private var shownLast = ""
    private var isAfterGap = false

    @Synchronized
    fun push(piece: String) {
        text.append(piece)
        process(isEnd = false)
    }

    /** Shows what was held back. */
    @Synchronized
    fun end() = process(isEnd = true)

    @Synchronized
    fun reset() {
        text.clear()
        position = 0
        fence = 0
        shownLast = ""
        isAfterGap = false
    }

    private fun process(isEnd: Boolean) {
        while (position < text.length) {
            val special = SPECIAL.matcher(text).run { if (find(position)) start() else text.length }
            if (special > position) {
                copy(special)
                continue
            }
            if (!step(isEnd)) return
        }
    }

    /** Handles the special character at [position]. False if more text is needed to decide what it is. */
    private fun step(isEnd: Boolean): Boolean {
        var isUndecided = false
        fun at(pattern: Pattern): Matcher? {
            val matcher = pattern.matcher(text).region(position, text.length).useTransparentBounds(true).useAnchoringBounds(false)
            val found = matcher.lookingAt()
            if (!isEnd && matcher.hitEnd()) isUndecided = true
            return matcher.takeIf { found && !isUndecided }
        }

        val isPlain = !isCode && fence == 0
        when (text[position]) {
            '`' -> if (!isCode) {
                val run = at(TICKS) ?: return false
                val isLineStart = text.substring(text.lastIndexOf("\n", position) + 1, position).all { it in LINE_START }
                val length = run.end() - position
                if (fence > 0) {
                    if (length >= fence && isLineStart) fence = 0
                } else {
                    at(INLINE_CODE)?.let { return replace(it.end(), clean(it.group(), isCode = true)) }
                    if (isUndecided) return false
                    if (length >= 3 && isLineStart) fence = length
                }
                return copy(run.end())
            }
            '\\' -> if (isPlain) {
                if (position + 1 == text.length && !isEnd) return false
                return copy(minOf(position + 2, text.length))
            }
            '!', '[' -> {
                at(LINK)?.let { link ->
                    val label = clean(link.group("label"), isCode = !isPlain)
                    if (text[position] == '[' && !isForeign(link.group("address"))) return replace(link.end(), "[$label" + text.substring(link.end("label"), link.end()))
                    return remove(link.end(), if (CITATION.matches(label)) "[$label]" else label)
                }
                if (isUndecided) return false
                if (isPlain) at(DEFINITION)?.let { if (isForeign(it.group("address"))) return remove(it.end(), "") }
            }
            // what the pattern for links does not recognise, but another program might
            ']' -> at(ADDRESS)?.let { if (isForeign(it.group("address"))) return remove(position + 1, "]") }
            '<' -> if (isPlain) {
                at(AUTOLINK)?.let { return remove(it.end(), REMOVED) }
                at(TAG)?.let { return remove(it.end(), "") }
            }
            else -> if (isPlain) {
                at(URL)?.let { url ->
                    val address = url.group().trimEnd { it in PUNCTUATION }
                    return if (isForeign(address)) remove(position + address.length, REMOVED) else copy(position + address.length)
                }
            }
        }
        return !isUndecided && copy(position + 1)
    }

    private fun copy(end: Int): Boolean = replace(end, text.substring(position, end))

    private fun remove(end: Int, rest: String): Boolean {
        isAfterGap = true
        replace(end, rest)
        isAfterGap = true
        return true
    }

    private fun replace(end: Int, shown: String): Boolean {
        position = end
        if (shown.isEmpty()) return true
        show(if (isAfterGap && mayJoin(shown[0])) " $shown" else shown)
        shownLast = (shownLast + shown.takeLast(5)).takeLast(5)
        isAfterGap = false
        return true
    }

    private fun mayJoin(next: Char): Boolean {
        val last = shownLast.lastOrNull() ?: return false
        return when {
            next.isLetterOrDigit() || next == '/' -> last.isLetterOrDigit() || last in ":/."
            next == '(' || next == '[' -> last == ']'
            next == ':' && last == ']' -> true
            else -> next in ":." && ADDRESS_BEGIN.containsMatchIn(shownLast)
        }
    }

    private fun clean(part: String, isCode: Boolean) = clean(part, ownOrigins, isCode)

    private fun isForeign(written: String): Boolean {
        val address = written.removePrefix("<").replace(IGNORED, "").lowercase()
        if (ownOrigins.any { address == it || address.startsWith("$it/") }) return false
        return ENTITY.containsMatchIn(address) || SCHEME.matchesAt(address, 0) || address.startsWith("//") || address.startsWith("www.")
    }

    internal companion object {
        const val REMOVED = "(link removed)"

        fun clean(text: String, ownOrigins: Collection<String>, isCode: Boolean = false): String {
            val result = StringBuilder()
            LinkFilter(ownOrigins, isCode) { result.append(it) }.apply { push(text); end() }
            return result.toString()
        }

        /** What may stand in front of a block of code: the marks of quotes and lists. */
        private const val LINE_START = " \t>*+-.)0123456789"
        private const val PUNCTUATION = ".,;:!?)*_]'"
        private val SPECIAL = Pattern.compile("[`\\\\!\\[\\]<hfw]", Pattern.CASE_INSENSITIVE)
        private val TICKS = Pattern.compile("`++")
        private val INLINE_CODE = Pattern.compile("(`++)[^\\n]*?(?<!`)\\1(?!`)")
        private const val WHERE = "(?<address><[^<>\\n]*+>|(?:\\\\.|[^\\s()\\\\]|\\((?:\\\\.|[^\\s()\\\\]){0,1000}+\\))*+)"
        private val LINK = Pattern.compile(
            "!?\\[(?<label>(?:\\\\.|`[^`\\n]*`|\\[(?:\\\\.|[^\\[\\]\\\\]){0,300}+\\]|[^\\[\\]\\\\]){0,500}+)\\]" +
                "\\(\\s*+$WHERE(?:\\s++(?:\"[^\"]*+\"|'[^']*+'|\\([^()]*+\\)))?+\\s*+\\)",
        )
        private val DEFINITION = Pattern.compile("(?<=(?:^|\\n)[ >*+\\-.)\\d]{0,8})\\[(?:\\\\.|[^\\[\\]\\\\]){1,500}+\\]:\\s*+$WHERE")
        private val ADDRESS = Pattern.compile("\\]\\(\\s*+$WHERE")
        private val AUTOLINK = Pattern.compile("<[a-z][a-z0-9+.-]{1,31}:[^\\s<>]*+>", Pattern.CASE_INSENSITIVE)
        private val TAG = Pattern.compile("</?[a-z][^<>]{0,300}?[\\s/\"'](?:src|srcset|href|xlink:href|action|formaction|data|poster|background|style)\\s*+=[^<>]*+>", Pattern.CASE_INSENSITIVE)
        private val URL = Pattern.compile("(?:https?|ftp)://[^\\s<>\"`|]*+|(?<![\\p{L}\\d.])www\\.[^\\s<>\"`|]++", Pattern.CASE_INSENSITIVE)
        private val CITATION = Regex("S\\s?\\d{1,3}(?:\\s*[,;]\\s*S?\\s?\\d{1,3})*")

        private val ADDRESS_BEGIN = Regex("(?:https?|ftp|www)$", RegexOption.IGNORE_CASE)

        /** Browsers leave out control characters, and Markdown the backslash in front of a character; a backslash also counts as a slash. */
        private val IGNORED = Regex("[\\p{Cntrl}\\s]|\\\\(?=[!-/:-@\\[-`{-~])")
        private val ENTITY = Regex("&#?\\w+;|\\\\")
        private val SCHEME = Regex("[a-z][a-z0-9+.-]*:")
    }
}

@Component
class LinkFilters(web: WebProperties) {
    private val origins = web.origins.mapNotNull { origin -> runCatching { URI(origin.lowercase()).run { "$scheme://$authority" } }.getOrNull() }.distinct()

    fun stream(show: (String) -> Unit) = LinkFilter(origins, isCode = false, show)
    fun clean(text: String) = LinkFilter.clean(text, origins)
}
