package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.AiTest
import de.unistuttgart.iste.meitrex.ai.llm.Budget
import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.fake.FakeDocproc
import de.unistuttgart.iste.meitrex.ai.fake.FakeOpenAiServer.Reply
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordDeletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordFileCreatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordInfoEvent
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MediaType
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

class IngestionTest(@Autowired val events: DomainEvents, @Autowired val sources: SourceStore, @Autowired val retries: Retries, @Autowired val budget: Budget) : AiTest() {
    private fun source(id: UUID = openRecord.id) = sources.source(id)!!
    private fun texts(id: UUID = openRecord.id) = sources.visibleSegments(listOf(id))[id].orEmpty().map { it.text }
    private fun count(table: String) = jdbc.sql("select count(*) from ai.$table").query(Int::class.java).single()

    @Test
    fun `an uploaded file becomes searchable pages with titles, summary and tags`() {
        docproc.document("Arrays", "", converted = true)
        events.publish(MediaRecordFileCreatedEvent(openRecord.id))
        await().untilAsserted { assertThat(jobState(openRecord.id)).isEqualTo("QUEUED") }
        work()
        assertThat(jobState(openRecord.id)).isEqualTo("DONE")
        assertThat(texts()).containsExactly("Arrays", "Text read from a picture")
        assertThat(source().summary).containsExactly("Example")
        assertThat(source().tags).containsExactly("Example")
        assertThat(source().warnings).isEmpty()
        assertThat(published.of<MediaRecordInfoEvent>().single().pageCount).isEqualTo(2)
        verify { media.standardizedFileStored(openRecord.id) }
        val (path, request) = docproc.requests.first()
        assertThat(path).isEqualTo("/v1/documents")
        assertThat(request.path("image").path("when").asString()).isEqualTo("NO_TEXT")
        assertThat(files.keys).allMatch { it.startsWith("thumbnails/") }.hasSize(2) // pictures for the vision model are gone
        assertThat(openAi.chatRequests().single { it.schemaName == "summary" }.raw).contains("known-tag")
    }

    @Test
    fun `an unchanged file is not processed again, a new one replaces the old`() {
        ingest(openRecord, "First version")
        ingest(openRecord, "Not read, because the file has not changed")
        assertThat(texts()).containsExactly("First version")
        etags[openRecord.id] = "v2"
        ingest(openRecord, "Second version", "More")
        assertThat(texts()).containsExactly("Second version", "More")
        assertThat(count("segment")).isEqualTo(2)
        maintenance.deleteFiles()
        assertThat(files).hasSize(2)
    }

    @Test
    fun `an interrupted extraction starts over and leaves nothing behind`() {
        docproc.document("Page one", "Page two", end = null)
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        worker.runDue()
        assertThat(jobState(openRecord.id)).isEqualTo("QUEUED")
        assertThat(texts()).isEmpty()
        docproc.document("Page one", "Page two")
        work()
        assertThat(texts()).containsExactly("Page one", "Page two")
        assertThat(count("segment")).isEqualTo(2)
        assertThat(files).hasSize(2)
    }

    @Test
    fun `after a crash another worker takes over and the dead one can no longer write`() {
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        val dead = queue.claim(heavy = true)!!
        assertThat(queue.claim(heavy = true)).isNull()
        jdbc.sql("update ai.job set lease_until = now() - interval '1 second'").update()
        docproc.document("Recovered")
        work()
        assertThat(texts()).containsExactly("Recovered")
        assertThatThrownBy { queue.write(dead, "ACTIVATE") { jdbc.sql("delete from ai.segment").update() } }.isInstanceOf(LeaseLostException::class.java)
        queue.finish(dead)
        assertThat(texts()).containsExactly("Recovered")
        assertThat(jobState(openRecord.id)).isEqualTo("DONE")
    }

    @Test
    fun `gives up on a broken file and says why to staff only`() {
        docproc.document("x", end = """{"type":"error","code":"ENCRYPTED","message":"The PDF needs a password.","retryable":false}""")
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        worker.runDue()
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
        api.asUser(lecturer).document("{ aiProcessingProblems(courseId: \"$course\") { mediaRecordId failure } }").execute()
            .path("aiProcessingProblems[0].failure").entity(String::class.java).isEqualTo("ENCRYPTED: The PDF needs a password.")
        api.asUser(student).document("{ aiProcessingProblems(courseId: \"$course\") { mediaRecordId } }").execute().errors().satisfy { assertThat(it).hasSize(1) }
        api.asUser(student).document("mutation { retryAiProcessing(mediaRecordId: \"${openRecord.id}\") { state } }").execute().errors().satisfy { assertThat(it).hasSize(1) }
        docproc.document("Repaired")
        api.asUser(lecturer).document("mutation { retryAiProcessing(mediaRecordId: \"${openRecord.id}\") { state queuePosition } }").execute()
            .path("retryAiProcessing.state").entity(String::class.java).isEqualTo("ENQUEUED")
        work()
        assertThat(texts()).containsExactly("Repaired")
    }

    private val lecturer = userInCourse(course, de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse.TUTOR)

    /** The code of the refusal, or null. */
    private fun retry(): Any? {
        var code: Any? = null
        api.asUser(lecturer).document("mutation { retryAiProcessing(mediaRecordId: \"${openRecord.id}\") { state } }").execute().errors().satisfy { code = it.firstOrNull()?.extensions?.get("code") }
        return code
    }

    @Test
    fun `is only done again if something may change, and costs only what is missing`() {
        ingest(openRecord, "Text", "")
        assertThat(source().warnings).isEmpty()
        openAi.requests.clear()
        docproc.requests.clear()
        assertThat(retry()).isEqualTo("NOTHING_TO_RETRY")
        assertThat(retries.helpful(listOf(openRecord.id))).isEmpty()
        assertThat(jobState(openRecord.id)).isEqualTo("DONE")

        // hidden slides stay hidden
        sources.setWarnings(openRecord.id, listOf("HIDDEN_SLIDES_IGNORED", "TRANSCRIPTION_SKIPPED"))
        assertThat(retry()).isEqualTo("NOTHING_TO_RETRY")
        sources.setWarnings(openRecord.id, listOf("IMAGES_FAILED"))
        assertThat(retry()).isNull()
        assertThat(jobState(openRecord.id)).isEqualTo("QUEUED")
        work()
        assertThat(docproc.requests.map { it.first }).doesNotContain("/v1/documents")
        assertThat(openAi.chatRequests().filter { it.model == "vision" }).isEmpty()
        assertThat(retry()).isEqualTo("NOTHING_TO_RETRY")

        settings.set("ai.model.vision", "better-vision", null)
        assertThat(retries.helpful(listOf(openRecord.id))).containsExactly(openRecord.id)
        assertThat(retry()).isNull()
        work()
        assertThat(openAi.chatRequests().filter { it.model == "better-vision" }).hasSize(1)
        assertThat(retry()).isEqualTo("NOTHING_TO_RETRY")
    }

    @Test
    fun `is done again five times a day at most, and not while it is waiting`() {
        docproc.document("x", end = encrypted)
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        worker.runDue()
        repeat(5) {
            assertThat(retry()).isNull()
            assertThat(retry()).isNull()
            assertThat(jobState(openRecord.id)).isEqualTo("QUEUED")
            work()
        }
        assertThat(docproc.requests).hasSize(6)
        assertThat(retry()).isEqualTo("RETRY_LIMIT_REACHED")
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
    }

    @Test
    fun `a file that is queued again while it is processed waits behind the others`() {
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        val first = queue.claim(heavy = true)!!
        queue.enqueue(JobKind.MEDIA, lockedRecord.id)
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        queue.finish(first)
        assertThat(List(2) { queue.claim(heavy = true)!!.subjectId }).containsExactly(lockedRecord.id, openRecord.id)
    }

    @Test
    fun `does not store files of other types than pictures and sound`() {
        docproc.document("Text")
        docproc.lines = docproc.lines.map { it.replace("image/jpeg", "text/html") }
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        worker.runDue()
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
        assertThat(files).isEmpty()
        docproc.lines = docproc.lines.map { it.replace("text/html", "image/jpeg").replace("\"index\":0", "\"index\":100000") }
        assertThat(retry()).isNull()
        worker.runDue()
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
    }

    @Test
    fun `waits when the tokens of the installation are used up`() {
        jdbc.sql("insert into ai.usage (task, role, model, prompt_tokens, duration_ms, outcome) values ('x', 'CHAT', 'm', 1000, 1, 'OK')").update()
        settings.set(AiSettings.TOTAL_TOKENS_PER_DAY.key, 1000, null)
        await().until { budget.problem(null) != null }
        openAi.requests.clear()
        ingest(openRecord, "Text", "")
        assertThat(openAi.requests).isEmpty()
        assertThat(jobState(openRecord.id)).isEqualTo("QUEUED")
        assertThat(texts()).containsExactly("Text", "") // without waiting
        settings.set(AiSettings.TOTAL_TOKENS_PER_DAY.key, 0, null)
        work()
        assertThat(jobState(openRecord.id)).isEqualTo("DONE")
        assertThat(texts()).containsExactly("Text", "Text read from a picture")
    }

    @Test
    fun `stops trying after five attempts, but a busy docproc does not count`() {
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        docproc.status = 503
        docproc.lines = listOf("""{"type":"error","code":"BUSY","message":"busy","retryable":true}""")
        repeat(7) { again() }
        assertThat(jobState(openRecord.id)).isEqualTo("QUEUED")
        docproc.lines = listOf("""{"type":"error","code":"INTERNAL","message":"broken","retryable":true}""")
        repeat(5) { again() }
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
    }

    private fun again() {
        jdbc.sql("update ai.job set run_after = now()").update()
        worker.runDue()
    }

    @Test
    fun `a recording gets transcript and captions, and a retry pays only for what is missing`() {
        val video = openRecord.copy(type = MediaType.VIDEO)
        stub(listOf(video))
        openAi.transcribe = { call -> if (call in 1..2) null else "Spoken words $call" } // the SDK repeats a failed call once
        docproc.video()
        queue.enqueue(JobKind.MEDIA, video.id)
        worker.runDue()
        // visible although one transcript is missing
        assertThat(texts()).hasSize(2)
        assertThat(jobState(video.id)).isEqualTo("QUEUED")
        work()
        assertThat(jobState(video.id)).isEqualTo("DONE")
        assertThat(texts()).containsExactly("Text read from a picture\nSpoken words 0", "Text read from a picture\nSpoken words 3")
        assertThat(docproc.requests.count { it.first == "/v1/media" }).isEqualTo(1)
        assertThat(source().captions).startsWith("WEBVTT").contains("00:00:30.000 --> 00:00:34.000\nSpoken words 3")
        assertThat(count("chunk where text like '%Spoken words 3%'")).isEqualTo(1)
    }

    @Test
    fun `works without any model and catches up when there is one`() {
        listOf("chat", "utility", "vision").forEach { settings.set("ai.model.$it", " ", null) }
        settings.set("ai.enabled", false, null)
        ingest(openRecord, "Searchable without AI", "")
        assertThat(openAi.requests).isEmpty()
        assertThat(jobState(openRecord.id)).isEqualTo("DONE")
        assertThat(source().warnings).containsExactlyInAnyOrder(Warnings.IMAGES_OFF, Warnings.ENRICHMENT_OFF)
        settings.set("ai.enabled", true, null)
        maintenance.catchUp()
        work()
        assertThat(source().warnings).isEmpty()
        assertThat(texts()).containsExactly("Searchable without AI", "Text read from a picture")
    }

    @Test
    fun `finds the slides shown in a video`() {
        val video = openRecord.copy(type = MediaType.VIDEO)
        val slides = lockedRecord.copy(contentIds = listOf(open.id))
        stub(listOf(video, slides))
        ingest(slides, "Slide")
        docproc.video()
        queue.enqueue(JobKind.MEDIA, video.id)
        worker.runDue()
        val frame = sources.visibleSegments(listOf(video.id))[video.id]!!.first()
        val page = sources.visibleSegments(listOf(slides.id))[slides.id]!!.first()
        docproc.matches = listOf("""{"type":"match","leftId":"${frame.id}","rightId":"${page.id}","inliers":44}""", FakeDocproc.DONE)
        queue.enqueue(JobKind.LINK, open.id)
        work()
        assertThat(jdbc.sql("select segment2_id from ai.segment_link where content_id = :id").param("id", open.id).query(UUID::class.java).list()).containsExactly(page.id)
    }

    @Test
    fun `forgets deleted records and assessments`() {
        ingest(openRecord, "To be deleted")
        events.publish(AssessmentContentMutatedEvent(course, open.id, AssessmentType.QUIZ, listOf(AssessmentContentMutatedEvent.TaskInformation(UUID.randomUUID(), "What is a tree?"))))
        await().untilAsserted { assertThat(jobState(open.id, JobKind.ASSESSMENT)).isEqualTo("QUEUED") }
        work()
        assertThat(count("source")).isEqualTo(2)
        events.publish(MediaRecordDeletedEvent(openRecord.id))
        events.publish(ContentChangeEvent(listOf(open.id), CrudOperation.DELETE))
        await().untilAsserted { assertThat(count("source")).isZero() }
        assertThat(count("chunk")).isZero()
        assertThat(count("chunk_embedding")).isZero()
        maintenance.deleteFiles()
        assertThat(files).isEmpty()
    }

    @Test
    fun `a job that ends its process is given up after five attempts`() {
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        val claims = (1..8).map { queue.claim(heavy = true).also { jdbc.sql("update ai.job set lease_until = now() - interval '1 second'").update() } }
        assertThat(claims.count { it != null }).isEqualTo(5)
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
    }

    @Test
    fun `an error of the runtime ends the attempt, not the lease`() {
        every { media.fileInfo(any()) } throws OutOfMemoryError("a huge page")
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        runCatching { worker.runDue() }
        assertThat(jobState(openRecord.id)).isEqualTo("QUEUED")
    }

    private fun upload(etag: String, vararg pages: String, end: String? = FakeDocproc.DONE) {
        etags[openRecord.id] = etag
        docproc.document(*pages, converted = true, end = end)
        events.publish(MediaRecordFileCreatedEvent(openRecord.id))
        await().untilAsserted { assertThat(jobState(openRecord.id)).isEqualTo("QUEUED") }
    }

    private val encrypted = """{"type":"error","code":"ENCRYPTED","message":"password","retryable":false}"""

    @Test
    fun `the text of a replaced file disappears even if the new one cannot be read`() {
        upload("v1", "The solution, uploaded by mistake")
        work()
        assertThat(texts()).hasSize(1)
        upload("v2", "x", end = encrypted)
        assertThat(texts()).isEmpty() // at once, not when the job gets its turn
        work()
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
        assertThat(texts()).isEmpty()
        assertThat(files).isEmpty()
    }

    @Test
    fun `an old file that is uploaded again gets its preview again`() {
        upload("v1", "Slides")
        work()
        upload("v2", "x", end = encrypted)
        work()
        upload("v1", "Slides")
        work()
        verify(exactly = 2) { media.standardizedFileStored(openRecord.id) }
        // two uploads before the job runs: the file is the one already processed, but the media module has forgotten its preview
        upload("v1", "Slides")
        work()
        verify(exactly = 3) { media.standardizedFileStored(openRecord.id) }
        assertThat(texts()).containsExactly("Slides")
    }

    private fun transcribe(): MediaRecord {
        val video = openRecord.copy(type = MediaType.VIDEO)
        stub(listOf(video))
        docproc.video()
        queue.enqueue(JobKind.MEDIA, video.id)
        work()
        assertThat(jobState(video.id)).isEqualTo("DONE")
        return video
    }

    @Test
    fun `one refused piece of sound does not cost the others`() {
        openAi.transcriptionError = 400
        openAi.transcribe = { call -> if (call == 0) null else "Spoken words $call" }
        transcribe()
        assertThat(texts()).containsExactly("Text read from a picture", "Text read from a picture\nSpoken words 1")
        assertThat(source().captions).contains("Spoken words 1")
        assertThat(source().warnings).containsExactly(Warnings.TRANSCRIPTION_FAILED)
    }

    @Test
    fun `finished transcripts reach the segments also after a crash`() {
        val video = transcribe()
        jdbc.sql("update ai.segment set body = '', chunked = false").update() // as if the process had ended after the last piece
        queue.enqueue(JobKind.MEDIA, video.id)
        work()
        assertThat(texts()).allMatch { "This is what was said" in it }
        assertThat(source().language).isEqualTo("english")
    }

    @Test
    fun `a picture that the model refuses is not thrown away`() {
        openAi.script += Reply.Error(400, "I do not like this")
        ingest(openRecord, "")
        assertThat(source().warnings).containsExactly(Warnings.IMAGES_FAILED)
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        work()
        assertThat(source().warnings).isEmpty()
        assertThat(texts()).containsExactly("Text read from a picture")
    }

    @Test
    fun `does not repeat for ever what fails for good`() {
        settings.set("ai.enabled", false, null)
        ingest(openRecord, "")
        settings.set("ai.enabled", true, null)
        docproc.document("x", end = encrypted)
        maintenance.catchUp()
        work()
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
        maintenance.catchUp()
        assertThat(jobState(openRecord.id)).isEqualTo("FAILED")
    }

    @Test
    fun `an upload during a failing attempt does not wait for the next attempt`() {
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        val job = queue.claim(heavy = true)!!
        queue.enqueue(JobKind.MEDIA, openRecord.id)
        queue.retry(job, "X", null, null, counts = true)
        assertThat(queue.claim(heavy = true)?.attempt).isEqualTo(1)
    }

    @Test
    fun `files are deleted outside of the transaction, and later if the store does not answer`() {
        ingest(openRecord, "One", "Two")
        var broken = true
        every { storage.deleteAll(any(), any()) } answers {
            if (broken) error("no answer")
            secondArg<Collection<String>>().forEach { files.remove(it) }
        }
        events.publish(MediaRecordDeletedEvent(openRecord.id))
        await().untilAsserted { assertThat(count("source")).isZero() }
        verify(exactly = 0) { storage.delete(any(), any()) }
        work()
        assertThat(files).hasSize(2)
        broken = false
        work()
        assertThat(files).isEmpty()
    }

    @Test
    fun `status shows what is used`() {
        val deleted = UUID.randomUUID()
        every { courses.courseById(deleted) } throws IllegalArgumentException()
        jdbc.sql(
            """insert into ai.usage (task, role, model, prompt_tokens, duration_ms, outcome, course_id)
               values ('x', 'CHAT', 'm', 1000, 1, 'OK', :course), ('x', 'CHAT', 'm', 200, 1, 'OK', :deleted), ('x', 'CHAT', 'm', 34, 1, 'OK', null)""",
        ).param("course", course).param("deleted", deleted).update()
        api.asUser(superUser()).document("{ aiStatus { tokensLastDay tokenLimit courseTokenLimit topCourses { courseId title tokensLastDay } } }").execute().path("aiStatus")
            .matchesJson("""{"tokensLastDay": 1234, "tokenLimit": 200000000, "courseTokenLimit": 50000000, "topCourses": [{"courseId": "$course", "title": "Algorithms", "tokensLastDay": 1000}, {"courseId": "$deleted", "title": null, "tokensLastDay": 200}]}""")
    }

    @Test
    fun `status is for super users`() {
        api.asUser(superUser()).document("{ aiStatus { docprocReachable queued roles { role model available } } }").execute().path("aiStatus.docprocReachable").entity(Boolean::class.java).isEqualTo(true)
        api.asUser(student).document("{ aiStatus { queued } }").execute().errors().satisfy { assertThat(it).hasSize(1) }
    }
}
