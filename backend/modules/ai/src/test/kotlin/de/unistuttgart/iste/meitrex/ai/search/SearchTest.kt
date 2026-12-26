package de.unistuttgart.iste.meitrex.ai.search

import de.unistuttgart.iste.meitrex.ai.AiTest
import de.unistuttgart.iste.meitrex.ai.ingestion.JobKind
import de.unistuttgart.iste.meitrex.ai.web.DocumentController
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.membership
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import de.unistuttgart.iste.meitrex.ai.llm.CallContext
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.util.UUID

class SearchTest(@Autowired val hybrid: HybridSearch, @Autowired val documents: DocumentController, @Autowired val events: DomainEvents) : AiTest() {
    private val fields = "score __typename ... on MediaRecordSegmentSemanticSearchResult { mediaRecordSegment { id mediaRecordId thumbnail ... on DocumentRecordSegment { page text } } } ... on AssessmentSemanticSearchResult { assessmentId }"

    @Suppress("UNCHECKED_CAST")
    private fun search(text: String, user: LoggedInUser = student, arguments: String = ""): List<Map<String, Any?>> =
        api.asUser(user).document("{ semanticSearch(queryText: \"$text\"$arguments) { $fields } }").execute().path("semanticSearch").entityList(Map::class.java).get() as List<Map<String, Any?>>

    private fun List<Map<String, Any?>>.texts() = map { ((it["mediaRecordSegment"]) as Map<*, *>?)?.get("text") }
    private fun spaces() = embeddings.spaces().map { Triple(it.model, it.dimensions, it.active) }

    @Test
    fun `finds what the user may open, best first`() {
        ingest(openRecord, "Binary search needs sorted input", "Bubble sort is slow", "Lunch menu")
        ingest(lockedRecord, "Binary search in the exam")
        ingest(foreignRecord, "Binary search elsewhere")
        val found = search("binary search input")
        assertThat(found.texts().first()).isEqualTo("Binary search needs sorted input")
        assertThat(found.texts()).noneMatch { "exam" in it.toString() || "elsewhere" in it.toString() }
        val scores = found.map { (it["score"] as Number).toDouble() }
        assertThat(scores).isSorted().allMatch { it in 0.0..1.0 }
        assertThat((found.first()["mediaRecordSegment"] as Map<*, *>)["thumbnail"].toString()).startsWith("http://files/thumbnails/")
        assertThat(search("binary search", arguments = ", courseWhitelist: [\"$otherCourse\"]")).isEmpty()
        assertThat(search("binary search", userInCourse(course, UserRoleInCourse.TUTOR)).texts()).contains("Binary search in the exam")
        assertThat(search("   ")).isEmpty()
        assertThat(search("the of and '); drop table ai.chunk; --")).isEmpty()
    }

    @Test
    fun `follows the media module in who may open a file`() {
        ingest(openRecord, "Binary search needs sorted input")
        fun segments() = api.asUser(student).document("{ semanticSearch(queryText: \"binary\") { __typename } }").execute().path("semanticSearch").entityList(Any::class.java).get()
        assertThat(segments()).hasSize(1)
        assertThat(documents.segments(listOf(openRecord), student).single()).hasSize(1)
        // its content is still available
        every { media.recordIdsOpenTo(any(), any()) } returns emptySet()
        assertThat(segments()).isEmpty()
        assertThat(documents.segments(listOf(openRecord), student).single()).isEmpty()
    }

    @Test
    fun `the model index and full text each work alone`() {
        ingest(openRecord, "Hashtabellen haben Buckets", "Suchbäume sind sortiert")
        embeddings.reconcile()
        work()
        assertThat(spaces()).containsExactly(Triple("embed-small", 64, true))
        openAi.embeddingError = 500
        assertThat(search("Was ist der Unterschied zwischen einer Hashtabelle and the others?").texts()).containsExactly("Hashtabellen haben Buckets")
        openAi.embeddingError = null
        jdbc.sql("update ai.chunk set text = 'x'").update()
        assertThat(search("Hashtabellen haben Buckets").texts().first()).isEqualTo("Hashtabellen haben Buckets")
    }

    @Test
    fun `after a change of the model the old index serves until the new one is complete`() {
        ingest(openRecord, "Graph search", "Tree search")
        embeddings.reconcile()
        work()
        settings.set("ai.model.embedding", "embed-large", null)
        embeddings.reconcile()
        assertThat(spaces()).containsExactly(Triple("embed-small", 64, true), Triple("embed-large", 128, false))
        openAi.requests.clear()
        assertThat(search("graph")).isNotEmpty()
        assertThat(openAi.requests.map { it.model }).containsOnly("embed-small")
        openAi.embeddingError = 503
        worker.runDue()
        assertThat(spaces()).hasSize(2)
        openAi.embeddingError = null
        // text that arrives meanwhile goes into both
        etags[openRecord.id] = "v2"
        ingest(openRecord, "Graph search", "Tree search", "Third page")
        work()
        assertThat(spaces()).containsExactly(Triple("embed-large", 128, true))
        assertThat(jdbc.sql("select count(*) from ai.chunk_embedding").query(Int::class.java).single()).isEqualTo(3)
        openAi.requests.clear()
        assertThat(search("graph")).isNotEmpty()
        assertThat(openAi.requests.map { it.model }).containsOnly("embed-large")
    }

    @Test
    fun `an unusable model leaves the index as it is`() {
        embeddings.reconcile()
        work()
        settings.set("ai.model.embedding", "unknown", null)
        openAi.embeddingError = 404
        embeddings.reconcile()
        assertThat(spaces()).containsExactly(Triple("embed-small", 64, true))
        assertThat(embeddings.lastProblem).contains("MISCONFIGURED")
    }

    @Test
    fun `one refused text does not keep the others out`() {
        embeddings.reconcile()
        work()
        openAi.poison = "Poison"
        ingest(openRecord, "Apples", "Poison", "Pears", "Plums")
        assertThat(jdbc.sql("select count(*) from ai.chunk_embedding").query(Int::class.java).single()).isEqualTo(4)
        openAi.poison = null
        assertThat(search("Poison").texts().first()).isEqualTo("Poison")
        val id = (search("Apples").first()["mediaRecordSegment"] as Map<*, *>)["id"]
        api.asUser(student).document("{ getSemanticallySimilarEntities(segmentId: \"$id\") { $fields } }").execute()
            .path("getSemanticallySimilarEntities").entityList(Any::class.java).hasSize(2)
        api.asUser(userInCourse(otherCourse)).document("{ getSemanticallySimilarEntities(segmentId: \"$id\") { score } }").execute().errors().satisfy { assertThat(it).hasSize(1) }
    }

    @Test
    fun `starting over during a build ends the old build`() {
        ingest(openRecord, "One", "Two", "Three")
        embeddings.reconcile()
        openAi.requests.clear()
        openAi.onEmbedding = { embeddings.rebuild() }
        val build = Thread.ofVirtual().start { worker.runDue() }
        val ended = build.join(Duration.ofSeconds(3))
        val requests = openAi.requests.size
        openAi.embeddingError = 500 // the only thing that ends an endless loop
        build.join()
        assertThat(ended).isTrue()
        assertThat(requests).isLessThan(10)
    }

    @Test
    fun `a course without AI sends nothing to a model and is found by its words`() {
        embeddings.reconcile()
        work()
        settings.set("ai.enabled", false, course)
        settings.set("ai.model.rerank", "reranker", null)
        openAi.requests.clear()
        ingest(openRecord, "Confidential script", "Confidential appendix", "")
        queue.enqueue(JobKind.ASSESSMENT, open.id, mapOf("tasks" to mapOf(UUID.randomUUID() to "Confidential question")))
        embeddings.reconcile()
        work()
        assertThat(search("confidential")).hasSize(3)
        assertThat(openAi.requests).isEmpty()

        settings.set("ai.enabled", true, course)
        embeddings.reconcile()
        maintenance.catchUp()
        work()
        fun vectors() = jdbc.sql("select count(*) from ai.chunk_embedding").query(Int::class.java).single()
        assertThat(vectors()).isEqualTo(4)
        assertThat(search("picture").texts()).contains("Text read from a picture")

        settings.set("ai.enabled", false, course)
        openAi.requests.clear()
        assertThat(search("confidential")).hasSize(3)
        assertThat(openAi.requests).isEmpty()
        embeddings.reconcile()
        assertThat(vectors()).describedAs("switching off and on again costs nothing").isEqualTo(4)
        embeddings.deleteWithoutConsent()
        assertThat(vectors()).isZero()
        settings.reset("ai.model.rerank", null)
    }

    @Test
    fun `a search over several courses shows a model only the text of those with AI`() {
        ingest(openRecord, "Shared topic one", "Shared topic two")
        ingest(foreignRecord, "Shared topic CONFIDENTIAL", "Shared topic CONFIDENTIAL again")
        settings.set("ai.enabled", false, otherCourse)
        settings.set("ai.model.rerank", "reranker", null)
        openAi.requests.clear()
        val both = testUser(UUID.randomUUID(), membership(course, UserRoleInCourse.TUTOR), membership(otherCourse, UserRoleInCourse.TUTOR))
        assertThat(search("shared topic", both)).hasSize(4)
        assertThat(openAi.requests.map { it.model }).contains("reranker")
        assertThat(openAi.requests.joinToString { it.raw }).doesNotContain("CONFIDENTIAL")
        settings.reset("ai.model.rerank", null)
    }

    @Test
    fun `texts are not given up because the gateway refuses everything for a while`() {
        embeddings.reconcile()
        work()
        openAi.embeddingError = 400
        ingest(openRecord, "Apples", "Pears", "Plums")
        openAi.embeddingError = null
        embeddings.reconcile()
        work()
        jdbc.sql("update ai.chunk set text = 'x'").update()
        assertThat(search("Pears").texts().first()).isEqualTo("Pears")
    }

    @Test
    fun `a refused text gets another chance later`() {
        embeddings.reconcile()
        work()
        openAi.poison = "Poison"
        ingest(openRecord, "Apples", "Poison")
        openAi.poison = null
        openAi.requests.clear()
        embeddings.reconcile()
        work()
        assertThat(openAi.requests).isEmpty()
        jdbc.sql("update ai.chunk_embedding set refused_at = now() - interval '2 days' where embedding is null").update()
        embeddings.reconcile()
        work()
        assertThat(jdbc.sql("select count(*) from ai.chunk_embedding where embedding is not null").query(Int::class.java).single()).isEqualTo(2)
    }

    @Test
    fun `finds technical names and German compounds without a model`() {
        settings.set("ai.enabled", false, null)
        val pages = listOf(
            "Das Modell TCP/IP hat vier Schichten", "Ein Server mit Node.js", "Die Schnittstelle java.util.List hat eine Methode", "Starte das Programm main.py zuerst",
            "Eine client/server Architektur", "Verbinde mit und/oder", "Neu ist HTTP/2 mit Streams", "Zeiger in C++ sind schwierig", "Eigenschaften in C# sind einfach",
            "Suchbäume bleiben balanciert", "Der Mergesort ist stabil", "Information ohne Bezug",
        )
        ingest(openRecord, *pages.toTypedArray())
        mapOf(
            "TCP/IP" to 0, "tcp" to 0, "Node.js" to 1, "node" to 1, "java.util.List" to 2, "List" to 2, "main.py" to 3, "client/server" to 4, "client" to 4, "und/oder" to 5,
            "HTTP/2" to 6, "http" to 6, "C++" to 7, "C#" to 8, "Suchbaum" to 9, "Baum" to 9, "Bäume" to 9, "sort" to 10, "Was ist TCP/IP?" to 0,
        ).forEach { (query, page) -> assertThat(search(query).texts().firstOrNull()).describedAs(query).isEqualTo(pages[page]) }
        assertThat(search("C++").texts()).doesNotContain(pages[8])
        assertThat(search("form")).isEmpty()
    }

    @Test
    fun `links lead only to records that are linked now`() {
        val slides = lockedRecord.copy(contentIds = listOf(open.id))
        stub(listOf(openRecord, slides))
        ingest(openRecord, "Left")
        ingest(slides, "Right")
        val ids = jdbc.sql("select id from ai.segment order by body").query(UUID::class.java).list()
        jdbc.sql("insert into ai.segment_link values (:content, :left, :right, 30)").param("content", open.id).param("left", ids[0]).param("right", ids[1]).update()
        assertThat(documents.segmentLinks(listOf(open), student).single()).hasSize(1)
        stub(listOf(openRecord, slides.copy(contentIds = emptyList())))
        assertThat(documents.segmentLinks(listOf(open), student).single()).isEmpty()
        // also when docproc cannot compare anything at the moment
        docproc.status = 500
        queue.enqueue(JobKind.LINK, open.id)
        worker.runDue()
        assertThat(jdbc.sql("select count(*) from ai.segment_link").query(Int::class.java).single()).isZero()
    }

    @Test
    fun `searches count towards the limit, and go on without a model above it`() {
        ingest(openRecord, "Graph theory")
        embeddings.reconcile()
        work()
        openAi.requests.clear()
        search("graph")
        assertThat(jdbc.sql("select sum(prompt_tokens) from ai.usage where user_id = :id").param("id", student.id).query(Int::class.java).single()).isPositive()
        // What the search used is the token that is missing here.
        settings.set("ai.limits.tokens-per-day", 20_000, null)
        use(19_999, userId = student.id)
        openAi.requests.clear()
        assertThat(search("graph")).hasSize(1)
        assertThat(openAi.requests).isEmpty()
    }

    @Test
    fun `a reranker that hangs does not stop the search`() {
        ingest(openRecord, "alpha", "alpha beta")
        settings.set("ai.model.rerank", "reranker", null)
        openAi.rerankHangs = true
        val start = System.nanoTime()
        assertThat(search("alpha beta")).hasSize(2)
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(6))
        settings.reset("ai.model.rerank", null)
    }

    @Test
    fun `a reranker decides the order if there is one`() {
        ingest(openRecord, "alpha", "alpha beta gamma", "alpha beta")
        settings.set("ai.model.rerank", "reranker", null)
        try {
            assertThat(search("alpha beta gamma").texts()).containsExactly("alpha beta gamma", "alpha beta", "alpha")
        } finally {
            settings.reset("ai.model.rerank", null)
        }
    }

    @Test
    fun `assessments are found by their public text and only once`() {
        queue.enqueue(JobKind.ASSESSMENT, open.id, mapOf("tasks" to mapOf(UUID.randomUUID() to "What is recursion?", UUID.randomUUID() to "Recursion has a base case, true?")))
        queue.enqueue(JobKind.ASSESSMENT, locked.id, mapOf("tasks" to mapOf(UUID.randomUUID() to "Recursion in the exam")))
        work()
        assertThat(search("recursion").map { it["assessmentId"] }).containsExactly(open.id.toString())
    }

    private fun similarTo(id: UUID, user: LoggedInUser = student) =
        api.asUser(user).document("{ getSemanticallySimilarEntities(segmentId: \"$id\") { $fields } }").execute()

    private fun publishTasks(assessment: UUID, vararg tasks: Pair<UUID, String>) {
        events.publish(AssessmentContentMutatedEvent(course, assessment, AssessmentType.QUIZ, tasks.map { (id, text) -> AssessmentContentMutatedEvent.TaskInformation(id, text) }))
        await().untilAsserted { assertThat(jobState(assessment, JobKind.ASSESSMENT)).isEqualTo("QUEUED") }
        work()
    }

    @Test
    fun `finds material for a question by its item id, also after the wording has changed`() {
        ingest(openRecord, "Recursion needs a base case", "Lunch menu")
        ingest(lockedRecord, "Recursion in the exam")
        embeddings.reconcile()
        work()
        val (question, other, lockedQuestion) = List(3) { UUID.randomUUID() }
        publishTasks(locked.id, lockedQuestion to "Recursion, what else?")
        listOf("What is recursion?", "Explain the base case of recursion").forEach { wording ->
            publishTasks(open.id, question to wording, other to "What does recursion need?")
            val found = similarTo(question).path("getSemanticallySimilarEntities").entityList(Map::class.java).get() as List<Map<String, Any?>>
            assertThat(found.map { it["__typename"] }).containsOnly("MediaRecordSegmentSemanticSearchResult")
            assertThat(found.texts()).first().isEqualTo("Recursion needs a base case")
            assertThat(found.texts()).doesNotContain("Recursion in the exam")
        }
        fun refused(id: UUID, user: LoggedInUser) = similarTo(id, user).errors().satisfy { assertThat(it.single().extensions["code"]).isEqualTo("NOT_FOUND") }
        refused(lockedQuestion, student)
        refused(question, userInCourse(otherCourse))
        val tutor = userInCourse(course, UserRoleInCourse.TUTOR)
        assertThat((similarTo(lockedQuestion, tutor).path("getSemanticallySimilarEntities").entityList(Map::class.java).get() as List<Map<String, Any?>>).texts()).contains("Recursion in the exam")
        publishTasks(open.id, other to "What does recursion need?")
        refused(question, student)
    }

    /** Guards against changes that make the full text half worse. Paraphrases need a real embedding model and are not measured here. */
    @Test
    fun `finds the right page for a fixed set of questions`() {
        val set = JsonMapper().readTree(javaClass.getResourceAsStream("/retrieval/set.json"))
        settings.set("ai.enabled", false, null)
        ingest(openRecord, *set.path("pages").values().map { it.asString() }.toTypedArray())
        val ranks = set.path("questions").values().map { question ->
            val hits = hybrid.search(question.path("query").asString(), listOf(openRecord.id), 5, CallContext("test"))
            val pages = search(question.path("query").asString()).map { ((it["mediaRecordSegment"]) as Map<*, *>)["page"] }
            assertThat(hits).hasSameSizeAs(pages.take(5))
            pages.indexOf(question.path("page").asInt()) + 1
        }
        val recall = ranks.count { it in 1..3 } / ranks.size.toDouble()
        val reciprocal = ranks.sumOf { if (it > 0) 1.0 / it else 0.0 } / ranks.size
        println("Retrieval, full text only: recall@3 %.2f, MRR %.2f, ranks %s".format(recall, reciprocal, ranks))
        assertThat(recall).isGreaterThanOrEqualTo(set.path("baseline").path("recallAt3").asDouble() - 0.03)
        assertThat(reciprocal).isGreaterThanOrEqualTo(set.path("baseline").path("mrr").asDouble() - 0.03)
    }
}
