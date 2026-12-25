package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.content.service.ContentState
import de.unistuttgart.iste.meitrex.content.service.CourseState
import de.unistuttgart.iste.meitrex.content.service.StagePosition
import de.unistuttgart.iste.meitrex.content.service.nextLearningInterval
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.UUID

class LearningRulesTest {
    private val course = UUID.randomUUID()
    private val chapter = UUID.randomUUID()
    private val section = UUID.randomUUID()
    private val stages = List(4) { StagePosition(UUID.randomUUID(), section, chapter, course, position = it) }

    private fun content(stage: Int?, required: Boolean = true, learned: Boolean = false) =
        ContentState(UUID.randomUUID(), chapter, course, stage?.let { stages[it].id }, required, learned)

    private fun state(vararg contents: ContentState, inOrder: Boolean = true) =
        CourseState(contents.toList(), stages.shuffled(), inOrder)

    private fun CourseState.openStages() = stages.map { stage(it.id).available }

    @ParameterizedTest
    @CsvSource(
        "2, true, 1.0, 0, 4",
        "2, true, 0.5, 0, 3",
        "10, true, 1.0, 3, 17",
        "10, true, 0.0, 50, 1",
        "10, false, 1.0, 0, 5",
        "10, false, 0.0, 0, 1",
        "1, true, 0.2, 0, 1",
        "1, true, 0.9, 0, 2",
        "7, true, 0.9, 0, 13",
        "3, false, 1.0, 0, 1",
        "0, true, 1.0, 0, 1",
        "300, true, 1.0, 0, 365",
    )
    fun `learning interval follows the result`(current: Int, success: Boolean, correctness: Double, hints: Int, expected: Int) {
        assertThat(nextLearningInterval(current, success, correctness, hints, longest = 365)).isEqualTo(expected)
    }

    @Test
    fun `a stage opens once the required contents before it are learned`() {
        assertThat(state(content(0), content(1), content(2)).openStages()).containsExactly(true, false, false, false)
        assertThat(state(content(0, learned = true), content(1), content(2)).openStages()).containsExactly(true, true, false, false)
        assertThat(state(content(0, learned = true), content(0), content(1)).openStages()).containsExactly(true, false, false, false)
    }

    @Test
    fun `optional contents do not lock, and stages without required contents do not unlock`() {
        val optionalInFirst = content(0, required = false)
        assertThat(state(optionalInFirst, content(1)).openStages()).containsExactly(true, true, false, false)
        assertThat(state(content(0), content(1, required = false), content(2)).openStages()).containsExactly(true, false, false, false)
    }

    @Test
    fun `learned contents and contents outside of stages are always available`() {
        val learned = content(2, learned = true)
        val locked = content(2)
        val loose = content(null)
        val state = state(content(0), content(1), learned, locked, loose)
        assertThat(state.isAvailable(learned.id)).isTrue()
        assertThat(state.isAvailable(locked.id)).isFalse()
        assertThat(state.availableContentIds()).contains(learned.id, loose.id).doesNotContain(locked.id)
    }

    @Test
    fun `nothing in a closed chapter is available but what is learned`() {
        val learned = content(0, learned = true)
        val contents = listOf(learned, content(0), content(null))
        for (inOrder in listOf(true, false)) {
            val state = CourseState(contents, stages, inOrder, closedChapters = setOf(chapter))
            assertThat(state.openStages()).containsOnly(false)
            assertThat(state.availableContentIds()).containsExactly(learned.id)
        }
        assertThat(CourseState(contents, stages, true, closedChapters = setOf(UUID.randomUUID())).availableContentIds()).hasSize(3)
    }

    @Test
    fun `without order everything is open`() {
        assertThat(state(content(0), content(3), inOrder = false).openStages()).containsOnly(true)
    }

    @Test
    fun `progress is counted per stage, chapter and course`() {
        val state = state(content(0, learned = true), content(0), content(0, required = false, learned = true), content(null))
        assertThat(state.stage(stages[0].id).requiredProgress).isEqualTo(50.0)
        assertThat(state.stage(stages[0].id).optionalProgress).isEqualTo(100.0)
        assertThat(state.stage(stages[1].id).requiredProgress).isEqualTo(100.0)
        assertThat(state.progress().progress).isEqualTo(50.0)
        assertThat(state.progressOfChapter(chapter).totalContents).isEqualTo(4)
        assertThat(state.progressOfChapter(UUID.randomUUID()).progress).isEqualTo(100.0)
    }
}
