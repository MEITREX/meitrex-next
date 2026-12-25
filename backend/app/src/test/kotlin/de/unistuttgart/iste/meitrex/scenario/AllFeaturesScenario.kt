package de.unistuttgart.iste.meitrex.scenario

import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Base64

/** Has an application of its own, in which nothing is switched off for the sake of the test. The other scenarios would not notice if it did not start. */
class AllFeaturesScenario {
    @Test
    fun `with all features on the application starts and documents are searchable even while no model answers`() {
        docproc().use { docproc ->
            Meitrex(
                "all_features",
                "meitrex.docproc.enabled" to true,
                "meitrex.docproc.url" to docproc.url,
                "meitrex.ai.enabled" to true,
                "meitrex.ai.base-url" to "${docproc.url}/no-model-here",
                "meitrex.ai.models.chat" to "chat",
                "meitrex.ai.background" to true,
                "meitrex.programming.enabled" to true,
                "meitrex.programming.repositories-path" to Files.createTempDirectory("meitrex-git"),
                "meitrex.programming.token-key" to Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() }),
                "meitrex.programming.agent-secret" to "secret",
                "meitrex.programming.maintenance" to true,
                "meitrex.programming.public-url" to "https://meitrex.example", // EduIDE refuses http
                "meitrex.programming.eduide.enabled" to true,
                "meitrex.programming.eduide.url" to "http://localhost:1",
                "meitrex.media.upload-check-interval" to "1s",
            ).use { app ->
                val lecturer = app.signIn("lecturer", "course-creator")
                val student = app.signIn("student")
                val courseId = lecturer.createCourse("Data structures")
                val recordId = lecturer.uploadPdf("Hash tables")
                lecturer.createMediaContent(lecturer.createChapter(courseId, 1), "Slides", listOf(recordId))
                student.join(courseId)

                val available = student.run("query(\$id: UUID!) { publicSettings(courseId: \$id) { key value } }", "id" to courseId)
                    .list("/publicSettings").filter { it.text("/key").endsWith(".available") }.associate { it.text("/key") to it["value"].asBoolean() }
                assertThat(available).containsAllEntriesOf(mapOf("programming.available" to true, "programming.ide.available" to true, "ai.tutor.available" to true))

                val document = "query(\$id: UUID!) { mediaRecordsByIds(ids: [\$id]) { aiProcessingProgress { state failure } segments { ... on DocumentRecordSegment { page text thumbnail } } } }"
                await().atMost(Duration.ofSeconds(30)).untilAsserted {
                    val progress = lecturer.run(document, "id" to recordId).at("/mediaRecordsByIds/0/aiProcessingProgress")
                    assertThat(progress.text("/state")).describedAs(progress.toString()).isEqualTo("DONE")
                }
                val pages = student.run(document, "id" to recordId).list("/mediaRecordsByIds/0/segments")
                assertThat(pages).hasSize(2)
                assertThat(pages.first().text("/text")).contains("load factor")
                assertThat(Storage.download(pages.first().text("/thumbnail"))).isNotEmpty() // its bucket is made on first use

                val hits = student.run(
                    """query(${'$'}id: UUID!) {
                         semanticSearch(queryText: "load factor", courseWhitelist: [${'$'}id]) {
                           ... on MediaRecordSegmentSemanticSearchResult { mediaRecordSegment { mediaRecordId } }
                         }
                       }""",
                    "id" to courseId,
                ).list("/semanticSearch")
                assertThat(hits.map { it.uuid("/mediaRecordSegment/mediaRecordId") }).contains(recordId)

                val status = app.signIn("admin", "super-user").run("{ aiStatus { failed docprocReachable } }")["aiStatus"]
                assertThat(status).isEqualTo(json.readTree("""{"failed": 0, "docprocReachable": true}"""))
            }
        }
    }

    /** Answers every document with what the real service once answered to one of two pages. */
    private fun docproc() = object : AutoCloseable {
        private val answer = Files.readAllBytes(Path.of("../../services/docproc/contract/document.ndjson"))
        private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
            createContext("/readyz") { exchange -> exchange.use { it.sendResponseHeaders(200, -1) } }
            createContext("/v1/documents") { exchange ->
                exchange.use {
                    it.sendResponseHeaders(200, answer.size.toLong())
                    it.responseBody.write(answer)
                }
            }
            start()
        }
        val url = "http://localhost:${server.address.port}"
        override fun close() = server.stop(0)
    }
}
