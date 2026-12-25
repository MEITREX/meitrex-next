package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.AiTest
import de.unistuttgart.iste.meitrex.generated.dto.MediaType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.io.File

/** Reads real answers of services/docproc, which that service writes in its own tests. */
class DocprocContractTest(@Autowired val client: DocprocClient, @Autowired val sources: SourceStore) : AiTest() {
    private fun example(name: String): List<String> {
        val file = File("../../../services/docproc/contract/$name.ndjson")
        assumeTrue(file.exists(), "docproc has not written $file")
        return file.readLines()
    }

    private fun process(example: String, type: MediaType): List<Segment> {
        docproc.lines = example(example)
        val record = openRecord.copy(type = type)
        stub(listOf(record))
        queue.enqueue(JobKind.MEDIA, record.id)
        work()
        assertThat(jobState(record.id)).isEqualTo("DONE")
        return sources.visibleSegments(listOf(record.id)).getValue(record.id)
    }

    @Test
    fun `reads a presentation`() {
        val pages = process("document", MediaType.PRESENTATION)
        assertThat(pages).hasSize(2).allMatch { it.thumbnailKey != null }
        assertThat(pages.first().title).isEqualTo("Hash tables")
        assertThat(pages.first().text).contains("load factor")
        assertThat(pages.last().text).isEqualTo("Text read from a picture")
    }

    @Test
    fun `reads a recording`() {
        val segments = process("media", MediaType.VIDEO)
        assertThat(segments).hasSize(2).allMatch { it.isTimed && it.thumbnailKey != null }
        assertThat(segments.first().text).contains("Text read from a picture", "said in recording 0")
    }

    @Test
    fun `reads errors and matches`() {
        docproc.lines = example("document-error")
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        worker.runDue()
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
        docproc.matches = example("matches")
        val found = mutableListOf<String>()
        client.stream("/v1/matches", emptyMap()) { found += it.path("leftId").asString() + it.path("rightId").asString() + (it.path("inliers").asInt() >= 25) }
        assertThat(found).containsExactly("segment-0page-0true", "segment-1page-1true")
    }
}
