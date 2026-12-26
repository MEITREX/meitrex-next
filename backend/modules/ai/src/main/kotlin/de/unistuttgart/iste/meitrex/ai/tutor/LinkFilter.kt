package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.platform.security.WebProperties
import org.springframework.stereotype.Component
import java.net.URI
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Takes pictures and links to other places out of what a model writes. A document can make a model put data into an address,
 * and a picture sends it without a click.
 *
 * It does not parse Markdown, because programs disagree about what is a link in unusual text. Instead it breaks up what every
 * link, picture and tag needs: a space between `]` and `(` or `:`, between `!` and `[`, and after a `<` that does not look like
 * `List<String>`; an address becomes "(link removed)". Only links of a plain form into our own pages stay.
 *
 * Code is left alone if it is in the plain form that all programs read alike, see [code] and [codeLine]. At the first
 * backtick or bracket after which they may disagree [isRegular] ends, and the rest of the answer is treated as text.
 *
 * It works on pieces of a stream: what is not decided yet is held back. However the text is cut, the result is the same.
 */
class LinkFilter internal constructor(ownOrigins: Collection<String>, private val show: (String) -> Unit) {
    private val origins = ownOrigins.joinToString("|", "(?:", ")") { Pattern.quote(it) }.takeIf { ownOrigins.isNotEmpty() } ?: "(?!)"
    private val ownLink = pattern("\\]\\((?![^)]{0,500}www\\.)\\s{0,10}+(?:$origins(?=[/?#])|(?![\\\\/]{2}))(?:[^\\p{Cntrl}:\\\\&<>`|()\$]|&(?![#\\w]{0,30};|#)){0,500}\\)")
    private val ownAddress = pattern("$origins(?=[/?#\\s]|[.,;:!?)\\]\"'*_]{1,3}(?:\\s|\\z)|\\z)")

    private val text = StringBuilder()
    private var position = 0
    private var lineStart = 0
    private var last = ' '
    private var isRegular = true

    /** The number of spaces in front of the block of code we are in. */
    private var fence: Int? = null
    private var isInAddress = false

    @Synchronized
    fun push(piece: String) {
        piece.filterTo(text) { it != '\r' && it != '\u0000' }
        process(isEnd = false)
    }

    /** Shows what was held back, and closes a block of code: without its end some programs read it as text. */
    @Synchronized
    fun end() {
        process(isEnd = true)
        fence?.let { show((if (last == '\n') "" else "\n") + " ".repeat(it) + "```") }
        fence = null
    }

    @Synchronized
    fun reset() {
        text.clear()
        position = 0
        lineStart = 0
        last = ' '
        isRegular = true
        fence = null
        isInAddress = false
    }

    private fun process(isEnd: Boolean) {
        while (position < text.length) {
            val indent = fence
            val isDecided = when {
                isInAddress -> address(isEnd)
                indent != null -> codeLine(indent, isEnd)
                else -> {
                    val special = SPECIAL.matcher(text).run { if (find(position)) start() else text.length }
                    if (special > position) copy(special) else special(isEnd)
                }
            }
            if (!isDecided) return
        }
    }

    private inner class Next(private val isEnd: Boolean) {
        var isUndecided = false
            private set

        /** Whether [pattern] fits here. If that depends on what follows, null and [isUndecided]. */
        fun match(pattern: Pattern): Matcher? {
            val matcher = pattern.matcher(text).region(position, text.length).useTransparentBounds(true).useAnchoringBounds(false)
            val found = matcher.lookingAt()
            if (!isEnd && matcher.hitEnd()) isUndecided = true
            return matcher.takeIf { found && !isUndecided }
        }
    }

    /** Handles the special character at [position]. False if more text is needed to decide what it is. */
    private fun special(isEnd: Boolean): Boolean {
        val next = Next(isEnd)
        var breaks = false
        when (text[position]) {
            '`' -> return code(next)
            '!' -> breaks = next.match(IMAGE) != null
            ']' -> {
                next.match(ownLink)?.let { return copy(it.end()) }
                breaks = !next.isUndecided && next.match(LINK) != null
            }
            '<' -> if (next.match(TAG) != null) {
                breaks = next.match(GENERIC) == null
                if (!next.isUndecided && startsLine()) isRegular = false
            }
            '&' -> breaks = next.match(ENTITY) != null
            // formulas and the other kind of fence: not every program knows them
            '$', '~', '\\' -> if (next.match(DISPUTED) != null) isRegular = false
            else -> {
                next.match(ownAddress)?.let {
                    isRegular = false // some programs count a backtick behind it as part of it
                    return copy(it.end())
                }
                next.match(ADDRESS)?.takeUnless { next.isUndecided }?.let {
                    position = it.end()
                    show(if (last == '(') "link removed" else REMOVED)
                    last = ')'
                    isInAddress = true
                    return true
                }
            }
        }
        if (next.isUndecided) return false
        copy(position + 1)
        if (breaks) {
            show(" ")
            last = ' '
        }
        return true
    }

    /** Leaves out the rest of an address, but not the punctuation behind it. */
    private fun address(isEnd: Boolean): Boolean {
        val end = ADDRESS_END.matcher(text).run { if (find(position)) start() else text.length }
        var kept = end
        while (kept > position && end - kept < 10 && text[kept - 1] in PUNCTUATION) kept--
        position = kept
        if (end == text.length && !isEnd) return false
        isInAddress = false
        return true
    }

    /** Between single backticks in one line and without a link, or in a block that begins with three of them at the start of a line. */
    private fun code(next: Next): Boolean {
        val ticks = next.match(TICKS)
        if (isRegular && ticks != null) {
            val before = text.substring(lineStart, position)
            if (ticks.end() - position == 3 && before.length <= 3 && before.all { it == ' ' }) {
                next.match(FENCE)?.let {
                    copy(it.end())
                    fence = before.length
                    return true
                }
            } else if (ticks.end() - position == 1 && (position == 0 || text[position - 1] != '\\')) {
                next.match(INLINE_CODE)?.let { return copy(it.end()) }
            }
        }
        if (next.isUndecided) return false
        isRegular = false
        return copy(ticks!!.end())
    }

    /** The block ends with a line of three backticks that is indented like the first. A line further left might end a list, and the block with it. */
    private fun codeLine(indent: Int, isEnd: Boolean): Boolean {
        if (position == lineStart) {
            val next = Next(isEnd)
            val line = next.match(CODE_LINE)
            val fenceEnd = next.match(FENCE_END)
            if (next.isUndecided) return false
            val spaces = line!!.end(1) - position
            if (fenceEnd != null && spaces == indent) {
                fence = null
                return copy(fenceEnd.end())
            }
            val rest = line.group(2)
            if (rest == "```" || rest == null && spaces < indent) {
                fence = null
                isRegular = false
                return true
            }
        }
        return copy((text.indexOf('\n', position) + 1).takeIf { it > 0 } ?: text.length)
    }

    /** Whether only the marks of quotes and lists stand in front of [position] in its line. */
    private fun startsLine() = (lineStart..<position).all { text[it] in LINE_START }

    private fun copy(end: Int): Boolean {
        val shown = text.substring(position, end)
        shown.lastIndexOf('\n').let { if (it >= 0) lineStart = position + it + 1 }
        position = end
        last = shown.last()
        show(shown)
        return true
    }

    internal companion object {
        const val REMOVED = "(link removed)"

        fun clean(text: String, ownOrigins: Collection<String>): String {
            val result = StringBuilder()
            LinkFilter(ownOrigins) { result.append(it) }.apply { push(text); end() }
            return result.toString()
        }

        private fun pattern(regex: String): Pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE)

        private const val LINE_START = " \t>*+-.):0123456789"
        private const val PUNCTUATION = ".,;:!?)*_]'"
        private val SPECIAL = pattern("[`!\\]<&$~\\\\hfw]")
        private val IMAGE = pattern("!\\[")
        private val LINK = pattern("\\][(:]")
        private val TAG = pattern("<[a-z/!?]")
        private val GENERIC = pattern("<(?!/?(?:script|style)\\b)/?[a-z][\\w ,.&\\[\\]/-]{0,100}+[<>]")
        private val ENTITY = pattern("&(?:#|colon;|sol;|period;)")
        private val DISPUTED = pattern("\\$|~~~|\\\\[(\\[]")
        private val ADDRESS = pattern("(?:https?|ftp)\\\\?:\\\\?/\\\\?/|(?<![\\p{L}\\d])www\\\\?\\.")
        private val ADDRESS_END = pattern("[\\s<>\"`|\\[]|\\](?=\\()")
        private val TICKS = pattern("`{1,4}+")
        private val INLINE_CODE = pattern("`(?:[^`\\n\\\\|\\]]|\\](?!\\()){1,500}+`(?!`)")
        private val FENCE = pattern("```[\\w+#.-]{0,40}+\\n")
        private val FENCE_END = pattern(" {0,3}```[ \\t]{0,20}+(?:\\n|\\z)")
        private val CODE_LINE = pattern("( {0,100}+)[ \\t]{0,100}+(```|\\n|\\z)?")
    }
}

@Component
class LinkFilters(web: WebProperties) {
    private val origins = web.origins.mapNotNull { origin -> runCatching { URI(origin.lowercase()).run { "$scheme://$authority" } }.getOrNull() }.distinct()

    fun stream(show: (String) -> Unit) = LinkFilter(origins, show)
    fun clean(text: String) = LinkFilter.clean(text, origins)
}
