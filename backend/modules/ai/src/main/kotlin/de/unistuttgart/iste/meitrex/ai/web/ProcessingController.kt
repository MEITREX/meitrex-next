package de.unistuttgart.iste.meitrex.ai.web

import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.ingestion.DocprocClient
import de.unistuttgart.iste.meitrex.ai.ingestion.JobKind
import de.unistuttgart.iste.meitrex.ai.ingestion.Retries
import de.unistuttgart.iste.meitrex.ai.ingestion.SourceStore
import de.unistuttgart.iste.meitrex.ai.intOrNull
import de.unistuttgart.iste.meitrex.ai.llm.ModelGateway
import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import de.unistuttgart.iste.meitrex.ai.llm.Models
import de.unistuttgart.iste.meitrex.ai.llm.Usage
import de.unistuttgart.iste.meitrex.ai.search.Embeddings
import de.unistuttgart.iste.meitrex.ai.search.isStaffOf
import de.unistuttgart.iste.meitrex.ai.texts
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.uuid
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.generated.dto.AiCourseUse
import de.unistuttgart.iste.meitrex.generated.dto.AiEntityProcessingProgress
import de.unistuttgart.iste.meitrex.generated.dto.AiEntityProcessingState
import de.unistuttgart.iste.meitrex.generated.dto.AiProcessingProblem
import de.unistuttgart.iste.meitrex.generated.dto.AiRoleStatus
import de.unistuttgart.iste.meitrex.generated.dto.AiStatus
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSetAssessment
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.QuizAssessment
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.error.MissingGlobalPermissionsException
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireGlobalPermission
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Controller
import java.util.UUID

/** How far the processing of files and assessments is, and what administrators can do about it. */
@Controller
class ProcessingController(
    private val jdbc: JdbcClient,
    private val media: MediaApi,
    private val models: Models,
    private val gateway: ModelGateway,
    private val usage: Usage,
    private val embeddings: Embeddings,
    private val docproc: DocprocClient,
    private val sources: SourceStore,
    private val retries: Retries,
    private val courses: CourseApi,
    private val settings: SettingsService,
) {
    @BatchMapping(typeName = "MediaRecord", field = "aiProcessingProgress")
    fun ofRecords(records: List<MediaRecord>, @ContextValue currentUser: LoggedInUser): List<AiEntityProcessingProgress> =
        progress(JobKind.MEDIA, records.map { it.id to currentUser.isStaffOf(it) })

    @BatchMapping(typeName = "MediaContent", field = "aiProcessingProgress")
    fun ofMediaContents(contents: List<MediaContent>, @ContextValue currentUser: LoggedInUser): List<AiEntityProcessingProgress> =
        progress(JobKind.LINK, contents.map { it.id to currentUser.isStaffOf(it.metadata.courseId) }, withoutJob = AiEntityProcessingState.DONE)

    @BatchMapping(typeName = "QuizAssessment", field = "aiProcessingProgress")
    fun ofQuizzes(assessments: List<QuizAssessment>, @ContextValue currentUser: LoggedInUser) =
        progress(JobKind.ASSESSMENT, assessments.map { it.id to currentUser.isStaffOf(it.metadata.courseId) })

    @BatchMapping(typeName = "FlashcardSetAssessment", field = "aiProcessingProgress")
    fun ofFlashcardSets(assessments: List<FlashcardSetAssessment>, @ContextValue currentUser: LoggedInUser) =
        progress(JobKind.ASSESSMENT, assessments.map { it.id to currentUser.isStaffOf(it.metadata.courseId) })

    @BatchMapping(typeName = "AssignmentAssessment", field = "aiProcessingProgress")
    fun ofAssignments(assessments: List<AssignmentAssessment>, @ContextValue currentUser: LoggedInUser) =
        progress(JobKind.ASSESSMENT, assessments.map { it.id to currentUser.isStaffOf(it.metadata.courseId) })

    // Tags of assessments were never shown anywhere, so none are generated.
    @BatchMapping(typeName = "QuizAssessment", field = "suggestedTags")
    fun tagsOfQuizzes(assessments: List<QuizAssessment>) = assessments.map { emptyList<String>() }

    @BatchMapping(typeName = "FlashcardSetAssessment", field = "suggestedTags")
    fun tagsOfFlashcardSets(assessments: List<FlashcardSetAssessment>) = assessments.map { emptyList<String>() }

    @BatchMapping(typeName = "AssignmentAssessment", field = "suggestedTags")
    fun tagsOfAssignments(assessments: List<AssignmentAssessment>) = assessments.map { emptyList<String>() }

    private class JobState(val state: String, val visible: Boolean, val position: Int?, val failure: String?)

    /** [entities]: ids with whether the user may see the reasons of failures. */
    private fun progress(kind: JobKind, entities: List<Pair<UUID, Boolean>>, withoutJob: AiEntityProcessingState = AiEntityProcessingState.UNKNOWN): List<AiEntityProcessingProgress> {
        val ids = entities.map { it.first }
        val jobs = jdbc.sql(
            """select j.subject_id, j.state, j.stage in ('ENRICH', 'LINK') and exists(select 1 from ai.source s where s.id = j.subject_id and s.generation > 0) as visible,
                      case when j.state = 'QUEUED' then (select count(*) from ai.job o where o.state = 'QUEUED' and o.kind = j.kind
                                                          and (o.priority, o.created_at) < (j.priority, j.created_at)) end as position,
                      concat_ws(': ', j.error_code, j.error_detail) as failure
               from ai.job j where j.kind = :kind and j.subject_id = any(:ids::uuid[])""",
        ).param("kind", kind.name).param("ids", ids.toSqlArray())
            .query { rs, _ -> rs.uuid("subject_id") to JobState(rs.getString("state"), rs.getBoolean("visible"), rs.intOrNull("position"), rs.getString("failure")) }.list().toMap()
        val processed = sources.sources(ids)
        val retryable = if (kind == JobKind.MEDIA) retries.helpful(entities.filter { it.second }.map { it.first }) else emptySet()
        return entities.map { (id, showsReasons) ->
            val job = jobs[id]
            val state = when {
                // the text is there; what still runs are extras such as titles
                job != null && job.visible && job.state != "FAILED" -> AiEntityProcessingState.DONE
                job?.state == "QUEUED" -> AiEntityProcessingState.ENQUEUED
                job?.state == "RUNNING" -> AiEntityProcessingState.PROCESSING
                job?.state == "FAILED" -> AiEntityProcessingState.UNKNOWN
                job?.state == "DONE" || (processed[id]?.generation ?: 0) > 0 -> AiEntityProcessingState.DONE
                else -> withoutJob
            }
            AiEntityProcessingProgress(
                entityId = id,
                state = state,
                queuePosition = job?.position?.takeIf { state == AiEntityProcessingState.ENQUEUED },
                failure = job?.failure?.takeIf { showsReasons && job.state == "FAILED" },
                warnings = if (showsReasons) processed[id]?.warnings.orEmpty() else emptyList(),
                canRetry = id in retryable,
            )
        }
    }

    @MutationMapping
    fun retryAiProcessing(@Argument mediaRecordId: UUID, @ContextValue currentUser: LoggedInUser): AiEntityProcessingProgress {
        val record = media.mediaRecordsByIds(listOf(mediaRecordId)).firstOrNull() ?: throw MeitrexNotFoundException("MediaRecord", mediaRecordId)
        if (!currentUser.isStaffOf(record)) throw MissingGlobalPermissionsException()
        retries.retry(mediaRecordId, currentUser.id)
        return progress(JobKind.MEDIA, listOf(mediaRecordId to true)).single()
    }

    @QueryMapping
    fun aiProcessingProblems(@Argument courseId: UUID?, @ContextValue currentUser: LoggedInUser): List<AiProcessingProblem> {
        if (courseId == null) currentUser.requireGlobalPermission() else currentUser.requireAccessToCourse(courseId, UserRoleInCourse.TUTOR)
        val names = courseId?.let { id -> media.mediaRecordsByCourseId(id).associate { it.id to it.name } }
        val problems = jdbc.sql(
            """select coalesce(s.id, j.subject_id) as id, coalesce(s.name, '') as name, coalesce(s.warnings, '{}') as warnings,
                      nullif(concat_ws(': ', j.error_code, j.error_detail), '') as failure
               from (select * from ai.source where kind = 'MEDIA_RECORD') s
               full join (select * from ai.job where kind = 'MEDIA' and state = 'FAILED') j on j.subject_id = s.id
               where (j.id is not null or exists (select 1 from unnest(s.warnings) w where w not like '%\_OFF')) and (:all or coalesce(s.id, j.subject_id) = any(:ids::uuid[]))
               order by (j.id is null), name limit 500""",
        ).param("all", names == null).param("ids", names?.keys.orEmpty().toSqlArray()).query { rs, _ ->
            val id = rs.uuid("id")
            AiProcessingProblem(id, names?.get(id) ?: rs.getString("name"), rs.getString("failure"), rs.texts("warnings"), canRetry = false)
        }.list()
        val retryable = retries.helpful(problems.map { it.mediaRecordId })
        return problems.map { it.copy(canRetry = it.mediaRecordId in retryable) }
    }

    @QueryMapping
    fun aiStatus(@ContextValue currentUser: LoggedInUser): AiStatus {
        currentUser.requireGlobalPermission()
        val jobs = jdbc.sql("select state, count(*) as jobs from ai.job group by state").query { rs, _ -> rs.getString("state") to rs.getInt("jobs") }.list().toMap()
        val tokens = usage.tokensToday()
        return AiStatus(
            roles = ModelRole.entries.map { role ->
                val error = if (role == ModelRole.EMBEDDING) embeddings.lastProblem ?: gateway.lastError(role) else gateway.lastError(role)
                AiRoleStatus(role.key, models.nameOf(role), models.isAvailable(role) && error == null, error, (tokens[role] ?: 0).toCount())
            },
            queued = jobs["QUEUED"] ?: 0,
            running = jobs["RUNNING"] ?: 0,
            failed = jobs["FAILED"] ?: 0,
            docprocReachable = docproc.isReachable(),
            indexRebuildProgress = embeddings.progress(),
            tokensLastDay = usage.tokensInLastDay(null).toCount(),
            tokenLimit = settings.get(AiSettings.TOTAL_TOKENS_PER_DAY).takeIf { it > 0 },
            topCourses = usage.topCourses(5).map { (id, used) ->
                // null for a course that has been deleted since
                AiCourseUse(id, runCatching { courses.courseById(id).title }.getOrNull(), used.toCount())
            },
            courseTokenLimit = settings.get(AiSettings.COURSE_TOKENS_PER_DAY).takeIf { it > 0 },
        )
    }

    @MutationMapping
    fun rebuildSearchIndex(@ContextValue currentUser: LoggedInUser): AiStatus {
        currentUser.requireGlobalPermission()
        embeddings.rebuild()
        return aiStatus(currentUser)
    }

    private fun Long.toCount() = coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    private fun LoggedInUser.isStaffOf(record: MediaRecord) = isSuperUser || record.creatorId == id || record.courseIds.any { isStaffOf(it) }
}
