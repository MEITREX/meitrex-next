package de.unistuttgart.iste.meitrex.quiz

import de.unistuttgart.iste.meitrex.generated.dto.AssociationAnswerInput
import de.unistuttgart.iste.meitrex.generated.dto.ClozeBlankAnswerInput
import de.unistuttgart.iste.meitrex.generated.dto.QuestionAnswerInput
import de.unistuttgart.iste.meitrex.platform.util.plainText
import java.util.UUID
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class QuestionBodyTest {
    private fun answer(
        ticked: List<UUID>? = null,
        blanks: Map<Int, String>? = null,
        pairs: List<Pair<String, String>>? = null,
        text: String? = null,
        number: Double? = null,
        self: Boolean? = null,
    ) = QuestionAnswerInput(
        questionId = UUID.randomUUID(),
        selectedAnswerIds = ticked,
        blanks = blanks?.map { ClozeBlankAnswerInput(it.key, it.value) },
        associations = pairs?.map { AssociationAnswerInput(it.first, it.second) },
        text = text,
        number = number,
        selfAssessedCorrect = self,
    )

    private fun choice(text: String, correct: Boolean) = MultipleChoice.Answer(UUID.randomUUID(), text, correct, null)

    @Test
    fun `multiple choice needs exactly the correct answers`() {
        val (a, b, c) = listOf(choice("a", true), choice("b", true), choice("c", false))
        val question = MultipleChoice("?", listOf(a, b, c), null)
        assertThat(question.isCorrect(answer(ticked = listOf(b.id, a.id)))).isTrue()
        assertThat(question.isCorrect(answer(ticked = listOf(a.id)))).isFalse()
        assertThat(question.isCorrect(answer(ticked = listOf(a.id, b.id, c.id)))).isFalse()
        assertThat(question.isCorrect(answer())).isFalse()
    }

    @Test
    fun `answers keep their id when the question is edited`() {
        val old = MultipleChoice("?", listOf(choice("a", true), choice("b", false), choice("b", false)), null)
        val new = MultipleChoice("!", listOf(choice("b", true), choice("c", false), choice("b", false)), null).withIdsOf(old)
        assertThat(new.answers[0].id).isEqualTo(old.answers[1].id)
        assertThat(new.answers[2].id).isEqualTo(old.answers[2].id)
        assertThat(old.answers.map { it.id }).doesNotContain(new.answers[1].id)
    }

    @Test
    fun `every blank of a cloze has to be right`() {
        val question = Cloze(
            listOf(Cloze.Element("One and ", null, null), Cloze.Element(null, "two ", null), Cloze.Element(null, "three", null)),
            emptyList(), false, null,
        )
        assertThat(question.isCorrect(answer(blanks = mapOf(1 to " two", 2 to "three")))).isTrue()
        assertThat(question.isCorrect(answer(blanks = mapOf(1 to "two")))).isFalse()
        assertThat(question.isCorrect(answer(blanks = mapOf(1 to "three", 2 to "two")))).isFalse()
        assertThat(question.isCorrect(answer(blanks = mapOf(1 to "Two", 2 to "three")))).isFalse()
    }

    @Test
    fun `associations have to be complete and right`() {
        val question = Association("?", listOf(Association.Pair("a", "1", null), Association.Pair("b", "2", null)), null)
        assertThat(question.isCorrect(answer(pairs = listOf("b" to "2", "a" to "1")))).isTrue()
        assertThat(question.isCorrect(answer(pairs = listOf("a" to "1")))).isFalse()
        assertThat(question.isCorrect(answer(pairs = listOf("a" to "2", "b" to "1")))).isFalse()
        assertThat(question.isCorrect(answer(pairs = listOf("a" to "1", "b" to "2", "a" to "2")))).isFalse()
    }

    @Test
    fun `exact answers respect the case only if asked to`() {
        val question = ExactAnswer("?", listOf("Paris", "Lutetia"), caseSensitive = false, null, null)
        assertThat(question.isCorrect(answer(text = " lutetia "))).isTrue()
        assertThat(question.isCorrect(answer(text = "Rome"))).isFalse()
        assertThat(question.isCorrect(answer())).isFalse()
        assertThat(question.copy(caseSensitive = true).isCorrect(answer(text = "paris"))).isFalse()
    }

    @Test
    fun `numbers on the edge of the tolerance are right`() {
        val question = Numeric("?", 0.3, 0.1, null, null)
        assertThat(question.isCorrect(answer(number = 0.4))).isTrue()
        assertThat(question.isCorrect(answer(number = 0.2))).isTrue()
        assertThat(question.isCorrect(answer(number = 0.41))).isFalse()
        assertThat(question.isCorrect(answer(number = Double.POSITIVE_INFINITY))).describedAs("1e999").isFalse()
        assertThat(question.isCorrect(answer())).isFalse()
    }

    @Test
    fun `self assessment counts what the student says`() {
        val question = SelfAssessment("?", "!", null)
        assertThat(question.isCorrect(answer(self = true))).isTrue()
        assertThat(question.isCorrect(answer(self = false))).isFalse()
        assertThat(question.isCorrect(answer())).isFalse()
    }

    @Test
    fun `plain text of rich text`() {
        val slate = """[{"type":"paragraph","children":[{"text":"Hello "},{"type":"link","children":[{"text":"you"}]},{"text":"!"}]},{"children":[{"text":"Bye"}]}]"""
        assertThat(plainText(slate)).isEqualTo("Hello you!\nBye")
        assertThat(plainText(listOf(mapOf("children" to listOf(mapOf("text" to "parsed")))))).isEqualTo("parsed")
        assertThat(plainText("What is [1]?")).isEqualTo("What is [1]?")
        assertThat(plainText("[1, 2]")).isEqualTo("[1, 2]")
        assertThat(plainText("""[{"children":[{"text":""}]}]""")).isEmpty()
        assertThat(plainText(null)).isEmpty()
    }
}
