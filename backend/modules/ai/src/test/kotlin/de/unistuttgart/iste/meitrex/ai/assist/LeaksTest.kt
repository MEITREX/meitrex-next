package de.unistuttgart.iste.meitrex.ai.assist

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class LeaksTest {
    @Test
    fun `an option is found without the punctuation at its end`() {
        for (option in listOf("It is a stack.", "It is a stack!", "It is a stack?", " It is a stack ... ", "It is a stack…")) {
            assertThat("I would say it is a stack, because the last one comes first.".namesOption(option)).describedAs(option).isTrue()
            assertThat("Think of plates on a table.".namesOption(option)).describedAs(option).isFalse()
        }
    }

    @Test
    fun `ordinary words count as an option only if they are used as one, whatever their punctuation`() {
        for (option in listOf("Always", "always.", "Always!", "Always?", "No.", "None of these.")) {
            assertThat("There is always no need to look at none of these numbers.".namesOption(option)).describedAs(option).isFalse()
            assertThat("The right answer is \"${option.trim('.', '!', '?')}\".".namesOption(option)).describedAs(option).isTrue()
        }
    }

    @Test
    fun `an option of punctuation alone is found as it is`() {
        assertThat("Every statement ends with ; here.".namesOption(";")).isTrue()
        assertThat("What ends the call f(...)?".namesOption("...")).isTrue()
        assertThat("What ends it?".namesOption("...")).isFalse()
        assertThat("What ends it?".namesOption(" ")).isFalse()
    }
}
