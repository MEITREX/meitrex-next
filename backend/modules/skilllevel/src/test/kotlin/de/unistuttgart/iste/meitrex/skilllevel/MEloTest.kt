package de.unistuttgart.iste.meitrex.skilllevel

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.exp

/** The expected numbers are worked out as in the tests of the old service. */
class MEloTest {
    private class Value(override var rating: Float = 0f, override var attempts: Int = 0) : Rating

    private fun sigmoid(x: Float) = (1 / (1 + exp(-x.toDouble()))).toFloat()

    @Test
    fun `one new ability`() {
        for ((correct, expected) in listOf(true to 0.5f, false to -0.5f)) {
            val (item, ability) = Value() to Value()
            assertThat(MElo.rate(item, listOf(ability), correct)).isEqualTo(0.5f)
            assertThat(item.rating).isEqualTo(-expected)
            assertThat(ability.rating).isEqualTo(expected)
            assertThat(item.attempts).isEqualTo(1)
            assertThat(ability.attempts).isEqualTo(1)
        }
    }

    @Test
    fun `several new abilities share the change`() {
        for (count in 2..4) for (response in listOf(1f, 0f)) {
            val (item, abilities) = Value() to List(count) { Value() }
            MElo.rate(item, abilities, correct = response == 1f)
            val share = 0.5f / (count * abs(response - 0.5f * (1f / count)))
            assertThat(item.rating).isEqualTo(0.5f - response)
            assertThat(abilities).allSatisfy { assertThat(it.rating).isCloseTo(share * (response - 0.5f), within()) }
        }
    }

    @Test
    fun `later answers count less`() {
        val (first, second, ability) = Triple(Value(), Value(), Value())
        MElo.rate(first, listOf(ability), true)
        MElo.rate(second, listOf(ability), true)
        val prediction = sigmoid(0.5f)
        assertThat(second.rating).isEqualTo(prediction - 1f)
        assertThat(ability.rating).isEqualTo((0.5f + (1 / (1 + 0.05)) * (1f - prediction)).toFloat())
    }

    @Test
    fun `a second attempt at the same item`() {
        val (item, ability) = Value() to Value()
        MElo.rate(item, listOf(ability), true)
        MElo.rate(item, listOf(ability), false)
        val prediction = sigmoid(1f)
        assertThat(item.rating).isEqualTo(-0.5f + prediction * (1 / (1 + 0.05f)))
        assertThat(ability.rating).isEqualTo(0.5f - prediction * (1 / (1 + 0.05f)))
    }

    @Test
    fun `existing ratings are the starting point`() {
        val (item, ability) = Value(-1.3f) to Value(0.9f)
        MElo.rate(item, listOf(ability), false)
        val prediction = sigmoid(0.9f + 1.3f)
        assertThat(item.rating).isEqualTo(-1.3f + prediction)
        assertThat(ability.rating).isEqualTo(0.9f - prediction)
    }

    @Test
    fun `items with different combinations of abilities`() {
        val skills = List(4) { Value() }
        val (item1, item2, item3) = List(3) { Value() }
        MElo.rate(item1, skills.take(3), true)
        MElo.rate(item2, listOf(skills[1]), false)
        MElo.rate(item3, skills, true)

        var share = 0.5f / (3 * abs(1f - (1 / 3f) * 0.5f))
        val a = share * 0.5f
        val predicted2 = sigmoid(a)
        val b = a + (1 / (1 + 0.05f)) * (0f - predicted2)
        val predicted3 = sigmoid((a + b + a) / 4)
        share = abs(predicted3 - 1f) / (abs(1f - 0.25f * sigmoid(b)) + 2 * abs(1f - 0.25f * sigmoid(a)) + abs(1f - 0.25f * 0.5f))
        assertThat(item1.rating).isEqualTo(-0.5f)
        assertThat(item2.rating).isEqualTo(predicted2)
        assertThat(item3.rating).isCloseTo(predicted3 - 1f, within())
        assertThat(skills[0].rating).isCloseTo(a + (1 / (1 + 0.05f)) * share * (1f - sigmoid(a)), within())
        assertThat(skills[1].rating).isCloseTo(b + (1 / (1 + 0.1f)) * share * (1f - sigmoid(b)), within())
        assertThat(skills[2].rating).isEqualTo(skills[0].rating)
        assertThat(skills[3].rating).isCloseTo(share * 0.5f, within())
    }

    @Test
    fun `a certain prediction does not produce NaN`() {
        val ability = Value(40f)
        MElo.rate(Value(), listOf(ability), true)
        assertThat(ability.rating).isEqualTo(40f)
    }

    private fun within() = org.assertj.core.data.Offset.offset(1e-6f)
}
