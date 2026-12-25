package de.unistuttgart.iste.meitrex.ai.llm

/**
 * Keeps reasoning out of answers. Models write it as `<think>...</think>` in front of the answer, but many chat templates put
 * the opening tag into the prompt, and then only the closing tag tells that everything before it was reasoning. Text of a model
 * that may do this is held back until that tag or the end of the answer; [reset] takes back what was shown by mistake.
 */
class ThoughtFilter(private var isTrusted: Boolean, private val reset: () -> Unit = {}, private val show: (String) -> Unit = {}) {
    private val text = StringBuilder()
    private var shown = 0

    /** There was a closing tag without an opening one. */
    var hadUnopenedThought = false
        private set

    fun push(piece: String) {
        var from = (text.length - CLOSE.length + 1).coerceAtLeast(0)
        text.append(piece)
        while (true) {
            val end = text.indexOf(CLOSE, from)
            if (end < 0) break
            if (!text.startsWith(OPEN, begin())) hadUnopenedThought = true
            if (shown > 0) reset()
            text.delete(0, end + CLOSE.length)
            shown = 0
            from = 0
            isTrusted = true
        }
        if (isTrusted && !mayBeThought()) showUntil(text.length - CLOSE.indices.last { text.endsWith(CLOSE.take(it)) })
    }

    /** The answer. An incomplete one that may consist of reasoning is left out. */
    fun end(isComplete: Boolean): String {
        if (text.startsWith(OPEN, begin()) || !isTrusted && !isComplete) return ""
        showUntil(text.length)
        return text.substring(begin())
    }

    private fun begin() = text.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) text.length else it }

    private fun mayBeThought(): Boolean {
        val begin = begin()
        return text.startsWith(OPEN, begin) || text.length - begin < OPEN.length && OPEN.startsWith(text.substring(begin))
    }

    private fun showUntil(end: Int) {
        val start = maxOf(shown, begin())
        if (end <= start) return
        show(text.substring(start, end))
        shown = end
    }

    private companion object {
        const val OPEN = "<think>"
        const val CLOSE = "</think>"
    }
}
