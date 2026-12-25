package de.unistuttgart.iste.meitrex.ai.web

import de.unistuttgart.iste.meitrex.ai.ingestion.AiFiles
import de.unistuttgart.iste.meitrex.ai.ingestion.Segment
import de.unistuttgart.iste.meitrex.ai.ingestion.Source
import de.unistuttgart.iste.meitrex.ai.ingestion.SourceKind
import de.unistuttgart.iste.meitrex.ai.ingestion.SourceStore
import de.unistuttgart.iste.meitrex.ai.llm.Activity
import de.unistuttgart.iste.meitrex.ai.llm.CallContext
import de.unistuttgart.iste.meitrex.ai.llm.Limits
import de.unistuttgart.iste.meitrex.ai.search.AccessibleSources
import de.unistuttgart.iste.meitrex.ai.search.Hit
import de.unistuttgart.iste.meitrex.ai.search.HybridSearch
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.uuid
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentSemanticSearchResult
import de.unistuttgart.iste.meitrex.generated.dto.DocumentRecordSegment
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordSegment
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordSegmentLink
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordSegmentSemanticSearchResult
import de.unistuttgart.iste.meitrex.generated.dto.SemanticSearchResult
import de.unistuttgart.iste.meitrex.generated.dto.VideoRecordSegment
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.security.CURRENT_USER
import graphql.GraphQLContext
import org.dataloader.DataLoader
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Controller
import reactor.core.publisher.Mono
import java.util.UUID
import java.util.concurrent.CompletableFuture

@Controller
class DocumentController(
    private val search: HybridSearch,
    private val accessible: AccessibleSources,
    private val sources: SourceStore,
    private val files: AiFiles,
    private val media: MediaApi,
    private val limits: Limits,
    private val jdbc: JdbcClient,
    loaders: BatchLoaderRegistry,
) {
    init {
        // one check of what the user may read for all fields that need it, since that takes several queries
        loaders.forTypePair(UUID::class.java, Source::class.java).registerMappedBatchLoader { recordIds, env ->
            val user = env.getContext<GraphQLContext>()!!.get<LoggedInUser>(CURRENT_USER)!!
            Mono.fromCallable { sources.sources(accessible.readable(user, recordIds)) }
        }
    }

    @QueryMapping
    fun semanticSearch(@Argument queryText: String, @Argument count: Int, @Argument courseWhitelist: List<UUID>?, @ContextValue currentUser: LoggedInUser): List<SemanticSearchResult> {
        val open = accessible.forUser(currentUser, courseWhitelist)
        // an assessment has the id of its content
        val places = open.recordIds + open.contentIds
        val activity = if (search.usesModels) limits.tryAdmit(currentUser.id, Activity.SEARCH, courseId = null) else null
        try {
            return search.search(queryText, places, count.coerceIn(1, 100), CallContext("search", currentUser.id), mayUseModels = activity != null).toResults()
        } finally {
            activity?.let(limits::settle)
        }
    }

    @QueryMapping
    fun getSemanticallySimilarEntities(
        @Argument segmentId: UUID,
        @Argument count: Int,
        @Argument excludeEntitiesWithSameParent: Boolean?,
        @Argument courseWhitelist: List<UUID>?,
        @ContextValue currentUser: LoggedInUser,
    ): List<SemanticSearchResult> {
        val everything = accessible.forUser(currentUser, null)
        val origin = sources.visibleSegmentsByIds(listOf(segmentId))[segmentId]?.takeIf { it.sourceId in everything.recordIds || it.sourceId in everything.contentIds }
            ?: throw MeitrexNotFoundException("Segment", segmentId)
        val open = if (courseWhitelist == null) everything else accessible.forUser(currentUser, courseWhitelist)
        val excluded = if (excludeEntitiesWithSameParent == true) setOf(origin.sourceId) else emptySet()
        // for a question or card, the material that explains it, not more questions
        val places = if (origin.sourceId in everything.recordIds) open.recordIds + open.contentIds else open.recordIds
        return search.similarTo(segmentId, origin.sourceId, places - excluded, count.coerceIn(1, 100)).toResults()
    }

    private fun List<Hit>.toResults(): List<SemanticSearchResult> {
        val segments = sources.visibleSegmentsByIds(filter { it.kind == SourceKind.MEDIA_RECORD }.map { it.segmentId })
        return distinctBy { if (it.kind == SourceKind.ASSESSMENT) it.sourceId else it.segmentId }.mapNotNull { hit ->
            when (hit.kind) {
                SourceKind.ASSESSMENT -> AssessmentSemanticSearchResult(hit.distance, hit.sourceId)
                SourceKind.MEDIA_RECORD -> segments[hit.segmentId]?.let { MediaRecordSegmentSemanticSearchResult(hit.distance, it.toDto()) }
            }
        }
    }

    private fun Segment.toDto(): MediaRecordSegment {
        val thumbnail = thumbnailKey?.let(files::url) ?: NO_PICTURE
        return if (isTimed) {
            VideoRecordSegment(id, sourceId, startSeconds!!.toInt(), screenText, body, thumbnail, title)
        } else {
            DocumentRecordSegment(id, sourceId, position, body, thumbnail, title)
        }
    }

    @BatchMapping(typeName = "MediaRecord")
    fun segments(records: List<MediaRecord>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecordSegment>> {
        val segments = sources.visibleSegments(accessible.readable(currentUser, records.map { it.id }))
        return records.map { segments[it.id].orEmpty().map { segment -> segment.toDto() } }
    }

    @SchemaMapping
    fun closedCaptions(record: MediaRecord, readable: DataLoader<UUID, Source>): CompletableFuture<String?> =
        readable.load(record.id).thenApply { it?.captions }

    @SchemaMapping
    fun suggestedTags(record: MediaRecord, readable: DataLoader<UUID, Source>): CompletableFuture<List<String>> =
        readable.load(record.id).thenApply { it?.tags.orEmpty() }

    @SchemaMapping
    fun summary(record: MediaRecord, readable: DataLoader<UUID, Source>): CompletableFuture<List<String>> =
        readable.load(record.id).thenApply { it?.summary.orEmpty() }

    @BatchMapping(typeName = "MediaContent")
    fun segmentLinks(contents: List<MediaContent>, @ContextValue currentUser: LoggedInUser): List<List<MediaRecordSegmentLink>> {
        val open = accessible.contentIds(currentUser, contents.map { it.metadata.courseId })
        val linked = media.mediaRecordIdsByContentIds(contents.map { it.id })
        val links = jdbc.sql("select content_id, segment1_id, segment2_id from ai.segment_link where content_id = any(:ids::uuid[]) order by score desc")
            .param("ids", contents.map { it.id }.filter { it in open }.toSqlArray())
            .query { rs, _ -> Triple(rs.uuid("content_id"), rs.uuid("segment1_id"), rs.uuid("segment2_id")) }.list()
        val segments = sources.visibleSegmentsByIds(links.flatMap { listOf(it.second, it.third) }.distinct())
        val byContent = links.groupBy({ it.first }) { (content, left, right) ->
            // the links are made in the background, so one may lead to a record that has been removed
            val ends = listOfNotNull(segments[left], segments[right]).filter { it.sourceId in linked[content].orEmpty() }
            if (ends.size == 2) MediaRecordSegmentLink(ends[0].toDto(), ends[1].toDto()) else null
        }
        return contents.map { byContent[it.id].orEmpty().filterNotNull() }
    }

    private companion object {
        /** Sound has no picture, but the field must have a value that an img element accepts. */
        const val NO_PICTURE = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 16 9'%3E%3Crect width='16' height='9' fill='%23cfd8dc'/%3E" +
            "%3Cpath d='M5 3.6h1.6L8.5 2v5L6.6 5.4H5z' fill='%23546e7a'/%3E%3C/svg%3E"
    }
}
