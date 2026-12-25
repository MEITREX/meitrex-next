package de.unistuttgart.iste.meitrex.ai.tutor

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class CitationsTest {
    @Test
    fun `finds the sentence in front of a marker`() {
        val checked = Citations.check("Intro. Trees have nodes [S1]. They are acyclic. [S2]\n- Graphs may not be [S1][S3]", setOf(1, 2, 3))
        assertThat(checked.markers).containsExactly(
            Marker(1, "Trees have nodes"), Marker(2, "They are acyclic"), Marker(1, "Graphs may not be"), Marker(3, "Graphs may not be"),
        )
    }

    @Test
    fun `normalises lists, removes unknown numbers and spares code`() {
        val checked = Citations.check("One [S1; 2, S40] and 【S2】 but\n```\nx[S40]\n```\nend [S40].", setOf(1, 2))
        assertThat(checked.text).isEqualTo("One [S1][S2] and [S2] but\n```\nx[S40]\n```\nend.")
    }

    @Test
    fun `quotes the passage that fits`() {
        val page = "Agenda for today. " + "Filler sentence about nothing. ".repeat(20) + "The load factor of a hash table is entries divided by buckets. Thank you."
        assertThat(Citations.quote("The load factor divides entries by buckets", page)).contains("load factor of a hash table").hasSizeLessThanOrEqualTo(400)
    }

    @Test
    fun `compares figures whatever their decimal separator`() {
        assertThat(Citations.figuresOccur("It is 0,75", "a factor of 0.75")).isTrue()
        assertThat(Citations.figuresOccur("It is 80 %", "a factor of 0.75")).isFalse()
    }
}
