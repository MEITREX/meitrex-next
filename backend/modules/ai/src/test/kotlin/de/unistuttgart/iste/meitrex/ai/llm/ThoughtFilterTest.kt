package de.unistuttgart.iste.meitrex.ai.llm

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ThoughtFilterTest {
    private fun stream(text: String, size: Int, isTrusted: Boolean = true, isComplete: Boolean = true): String {
        var shown = ""
        val filter = ThoughtFilter(isTrusted, { shown = "" }) { shown += it }
        text.chunked(size).forEach(filter::push)
        assertThat(filter.end(isComplete)).isEqualTo(shown)
        return shown
    }

    @Test
    fun `hides reasoning however the stream is cut`() {
        for (size in 1..12) {
            assertThat(stream("<think>a < b, so</think>\n\nThe answer", size)).isEqualTo("The answer")
            assertThat(stream("<thin air> is not a tag", size)).isEqualTo("<thin air> is not a tag")
            assertThat(stream("Plain", size)).isEqualTo("Plain")
            assertThat(stream("<think>never ends", size)).isEmpty()
        }
    }

    @Test
    fun `takes back reasoning whose beginning was in the prompt`() {
        for (size in 1..12) {
            assertThat(stream("is 3 < 4? yes</think>\n\nAnswer", size)).isEqualTo("Answer")
            assertThat(stream("one</think>two</think>Answer", size)).isEqualTo("Answer")
        }
    }

    @Test
    fun `shows nothing of an unknown model before it is clear what it is`() {
        val shown = StringBuilder()
        val filter = ThoughtFilter(isTrusted = false) { shown.append(it) }
        filter.push("Secret reasoning")
        assertThat(shown).isEmpty()
        filter.push("</think>Answer, ")
        filter.push("live")
        assertThat(shown.toString()).isEqualTo("Answer, live")
        assertThat(filter.hadUnopenedThought).isTrue()
        assertThat(stream("A plain answer", 3, isTrusted = false)).isEqualTo("A plain answer")
        assertThat(stream("Cut off, and who knows what it is", 3, isTrusted = false, isComplete = false)).isEmpty()
    }
}
