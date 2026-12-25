package de.unistuttgart.iste.meitrex.ai.ingestion

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ChunkerTest {
    @Test
    fun `cuts between sentences, repeats one and labels each piece`() {
        val chunks = Chunker.split((1..100).joinToString(" ") { "Sentence number $it says something." }, "Slides · 3")
        assertThat(chunks).hasSizeGreaterThan(2).allMatch { it.startsWith("Slides · 3\nSentence number") && it.endsWith("something.") && it.length < 1700 }
        assertThat(chunks[1].substringAfter('\n').substringBefore('.')).isEqualTo(chunks[0].trimEnd('.').substringAfterLast(". "))
        assertThat(Chunker.split("  \n ", "x")).isEmpty()
        assertThat(Chunker.split("a".repeat(5000), "x")).hasSize(4)
    }
}
