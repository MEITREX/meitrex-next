package de.unistuttgart.iste.meitrex.ai

import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.contracts.ai.AiTask
import de.unistuttgart.iste.meitrex.contracts.quiz.QuestionWithSolution
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource

/** The deployment has no AI: files still get pages, previews and full text search, and nothing calls a model. */
@TestPropertySource(properties = ["meitrex.ai.enabled=false"])
class AiDisabledTest(@Autowired val ai: AiApi) : AiTest() {
    @Test
    fun `everything that needs no model works`() {
        ingest(openRecord, "Linked lists", "")
        embeddings.reconcile()
        assertThat(jobState(openRecord.id)).isEqualTo("DONE")
        api.asUser(student).document("{ semanticSearch(queryText: \"linked list\") { score ... on MediaRecordSegmentSemanticSearchResult { mediaRecordSegment { thumbnail } } } }").execute()
            .path("semanticSearch").entityList(Any::class.java).hasSize(1)
        api.asUser(student).document("mutation { startTutorTurn(input: {question: \"x\", courseId: \"$course\"}) { id } }").execute()
            .errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("AI_DISABLED") }
        every { quizzes.questionWithSolution(any(), any()) } returns QuestionWithSolution(course, mockk())
        api.asUser(student).document("mutation { generateHint(questionId: \"$course\") { hint } }").execute()
            .errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("AI_DISABLED") }
        assertThat(ai.enabled).isFalse()
        assertThat(ai.complete(AiTask("x", "y", "z"))).isNull()
        assertThat(openAi.requests).isEmpty()
    }
}
