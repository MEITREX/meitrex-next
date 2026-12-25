package de.unistuttgart.iste.meitrex.ai.ingestion

import de.unistuttgart.iste.meitrex.ai.AiFeatures
import de.unistuttgart.iste.meitrex.ai.assist.ProactiveFeedbackStore
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentMediaRecordLinksSetEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent.ContentType
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordDeletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordFileCreatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.StudentCodeSubmittedEvent
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.OffsetDateTime

/** Listeners only write to the database: they run in a transaction, and models are slow. */
@Component
class AiListeners(
    private val queue: JobQueue,
    private val sources: SourceStore,
    private val media: MediaApi,
    private val feedback: ProactiveFeedbackStore,
    private val features: AiFeatures,
    private val jdbc: JdbcClient,
    private val json: JsonMapper,
) {
    @ApplicationModuleListener
    fun on(event: MediaRecordFileCreatedEvent) {
        media.fileInfo(event.mediaRecordId)?.let { sources.hideUnless(event.mediaRecordId, it.etag) }
        // even for a file seen before: the media module has forgotten its PDF and its number of pages
        queue.enqueue(JobKind.MEDIA, event.mediaRecordId, mapOf("force" to true))
    }

    @ApplicationModuleListener
    fun on(event: MediaRecordDeletedEvent) = sources.delete(listOf(event.mediaRecordId))

    @ApplicationModuleListener
    fun on(event: ContentMediaRecordLinksSetEvent) = queue.enqueue(JobKind.LINK, event.contentId)

    @ApplicationModuleListener
    fun on(event: AssessmentContentMutatedEvent) =
        queue.enqueue(JobKind.ASSESSMENT, event.assessmentId, mapOf("tasks" to event.taskInformationList.associate { it.taskId to it.publicText }))

    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation != CrudOperation.DELETE) return
        sources.delete(event.contentIds)
        feedback.deleteForAssessments(event.contentIds)
        jdbc.sql("delete from ai.student_code where assignment_id = any(:ids::uuid[])").param("ids", event.contentIds.toSqlArray()).update()
    }

    @ApplicationModuleListener
    fun on(event: ContentProgressedEvent) {
        if (event.contentType !in setOf(ContentType.QUIZ, ContentType.ASSIGNMENT, ContentType.PROGRAMMING) || !features.proactiveFeedback(null)) return
        queue.enqueue(
            JobKind.PROACTIVE_FEEDBACK, event.eventId,
            mapOf(
                "userId" to event.userId, "assessmentId" to event.contentId, "correctness" to event.correctness, "success" to event.success,
                "hintsUsed" to event.hintsUsed, "contentType" to event.contentType, "weakItemIds" to event.responses.filter { it.response < 0.5f }.map { it.itemId },
            ),
        )
    }

    @ApplicationModuleListener
    fun on(event: StudentCodeSubmittedEvent) {
        if (!features.mayReadCode(event.courseId)) return
        jdbc.sql(
            """insert into ai.student_code (student_id, assignment_id, course_id, commit_sha, files, submitted_at)
               values (:student, :assignment, :course, :sha, :files::jsonb, :time)
               on conflict (student_id, assignment_id) do update set
                   commit_sha = excluded.commit_sha, files = excluded.files, submitted_at = excluded.submitted_at
               where excluded.submitted_at >= ai.student_code.submitted_at""",
        ).param("student", event.studentId).param("assignment", event.assignmentId).param("course", event.courseId).param("sha", event.commitSha)
            .param("files", json.writeValueAsString(event.files.mapValues { it.value.replace("\u0000", "") }))
            .param("time", event.commitTimestamp ?: OffsetDateTime.now()).update()
    }
}
