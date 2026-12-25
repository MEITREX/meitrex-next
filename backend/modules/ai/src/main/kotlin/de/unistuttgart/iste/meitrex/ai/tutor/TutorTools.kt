package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.ai.AiFeatures
import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.ingestion.Segment
import de.unistuttgart.iste.meitrex.ai.ingestion.SourceStore
import de.unistuttgart.iste.meitrex.ai.ingestion.toClock
import de.unistuttgart.iste.meitrex.ai.llm.CallContext
import de.unistuttgart.iste.meitrex.ai.llm.ToolDefinition
import de.unistuttgart.iste.meitrex.ai.search.AccessibleSources
import de.unistuttgart.iste.meitrex.ai.search.HybridSearch
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.uuid
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.ai.CompletedContents
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.programming.ProgrammingApi
import org.springframework.beans.factory.ObjectProvider
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/** Who asks, and where. The model cannot change any of it. */
class ToolScope(
    val user: LoggedInUser,
    val chatId: UUID,
    /** Null in a chat about all courses. */
    val courseId: UUID?,
    /** Where the tutor is switched on: only their material may be used. */
    val courseIds: List<UUID>,
    /** Where it may read the student's code as well. */
    val codeCourseIds: List<UUID>,
)

/** A message for the model, which can then try something else. */
class ToolException(message: String) : RuntimeException(message)

class TutorTool(
    val definition: ToolDefinition,
    /** Shown to the user while the tool runs. */
    val detail: (JsonNode) -> String? = { null },
    val run: (ToolScope, JsonNode) -> String,
)

/**
 * Everything the tutor can do. All tools only read. They take the user from [ToolScope] and look up what the user may see on every
 * call, so nothing a document or a student writes can widen it. Quiz questions, solutions and hidden tests have no tool.
 */
@Component
class TutorTools(
    private val search: HybridSearch,
    private val accessible: AccessibleSources,
    private val sources: SourceStore,
    private val chats: ChatStore,
    private val contents: ContentApi,
    private val courses: CourseApi,
    private val programming: ProgrammingApi,
    private val completed: ObjectProvider<CompletedContents>,
    private val learner: Learner,
    private val features: AiFeatures,
    private val help: Help,
    private val jdbc: JdbcClient,
    private val json: JsonMapper,
) {
    fun scope(user: LoggedInUser, chat: Chat): ToolScope {
        val courseIds = accessible.courseIds(user, chat.courseId?.let(::listOf)).filter { features.isOn(AiSettings.TUTOR, it) }
        return ToolScope(user, chat.id, chat.courseId, courseIds, courseIds.filter { features.codeFeedback(it) })
    }

    fun availableIn(scope: ToolScope): List<TutorTool> = when {
        scope.courseIds.isEmpty() -> listOf(platformHelp)
        scope.codeCourseIds.isEmpty() -> all - getMyCode
        else -> all
    }

    private val searchMaterials = TutorTool(
        definition(
            "search_materials", "Searches slides, scripts and lecture recordings of the course. Returns numbered excerpts.",
            required = listOf("query"),
            "query" to mapOf("type" to "string", "description" to "What to look for, in the language of the material if you know it"),
            "content_id" to mapOf("type" to "string", "description" to "Only search in this content, an id from list_contents"),
        ),
        detail = { it.path("query").asString("").take(200) },
    ) { scope, arguments ->
        val query = arguments.path("query").asString("").ifBlank { throw ToolException("query is missing.") }
        val open = accessible.forUser(scope.user, scope.courseIds)
        val contentId = arguments.id("content_id")
        val records = if (contentId == null) open.recordIds else open.contentsOfRecord.filterValues { contentId in it }.keys
        val hits = search.search(query, records, 8, CallContext(TUTOR_TASK, scope.user.id, scope.courseId))
        if (hits.isEmpty()) return@TutorTool "Nothing found."
        val segments = sources.visibleSegmentsByIds(hits.map { it.segmentId })
        val origin = sources.sources(hits.map { it.sourceId }.distinct())
        hits.mapNotNull { hit ->
            val segment = segments[hit.segmentId] ?: return@mapNotNull null
            val source = origin[hit.sourceId] ?: return@mapNotNull null
            "[S${chats.register(scope.chatId, segment, source.objectVersion)}] ${source.name}, ${segment.place()}\n${hit.excerpt.substringAfter('\n').take(900)}"
        }.joinToString("\n\n")
    }

    private val readSource = TutorTool(
        definition(
            "read_source", "Reads the whole page or section behind a number from search_materials, and its neighbours.",
            required = listOf("number"),
            "number" to mapOf("type" to "integer", "description" to "3 for [S3]"),
            "before" to mapOf("type" to "integer", "description" to "How many pages before it, 0 to 2"),
            "after" to mapOf("type" to "integer", "description" to "How many pages after it, 0 to 4"),
        ),
        detail = { "S${it.path("number").asInt(0)}" },
    ) { scope, arguments ->
        val known = chats.sources(listOf(scope.chatId))[scope.chatId].orEmpty()[arguments.path("number").asInt(0)]
        val open = accessible.forUser(scope.user, scope.courseIds)
        if (known == null || known.sourceId !in open.recordIds) throw ToolException("There is no such source.")
        val source = sources.source(known.sourceId) ?: throw ToolException("There is no such source.")
        val first = known.position - arguments.path("before").asInt(0).coerceIn(0, 2)
        val last = known.position + arguments.path("after").asInt(0).coerceIn(0, 4)
        sources.visibleSegments(listOf(source.id))[source.id].orEmpty().filter { it.position in first..last }.joinToString("\n\n") { segment ->
            "[S${chats.register(scope.chatId, segment, source.objectVersion)}] ${source.name}, ${segment.place()}\n${segment.text.ifBlank { "(no text)" }}"
        }.ifEmpty { "The document has changed and no longer has this page." }
    }

    private val listContents = TutorTool(
        definition("list_contents", "Lists the chapters of the course with the contents the student can open now: name, type, suggested date, id.", required = emptyList()),
    ) { scope, _ ->
        val open = accessible.contentIds(scope.user, scope.courseIds)
        courseIdsOf(scope).joinToString("\n\n") { courseId ->
            val all = contents.contentsByCourseId(courseId)
            val visible = all.filter { it.id in open }
            val done = completed.ifAvailable?.completedBy(scope.user.id, visible.map { it.id })
            val chapters = courses.chaptersByCourseId(courseId).sortedBy { it.number }.joinToString("\n") { chapter ->
                val lines = visible.filter { it.metadata.chapterId == chapter.id }.joinToString("") {
                    val state = if (done == null) "" else if (it.id in done) ", done" else ", not done"
                    "\n- ${it.metadata.name} (${it.metadata.type}, suggested ${it.metadata.suggestedDate.toLocalDate()}$state, id ${it.id})"
                }
                val locked = all.count { it.metadata.chapterId == chapter.id && it.id !in open }
                "Chapter ${chapter.number}: ${chapter.title}$lines" + if (locked > 0) "\n- $locked more not open yet" else ""
            }
            "Course ${courses.courseById(courseId).title}\n$chapters"
        }
    }

    private val getMyProgress = TutorTool(
        definition("get_my_progress", "Progress per chapter and skill levels of the student who asks.", required = emptyList()),
    ) { scope, _ ->
        courseIdsOf(scope).joinToString("\n\n") { courseId ->
            val chapters = courses.chaptersByCourseId(courseId).sortedBy { it.number }.joinToString("\n") {
                val progress = contents.progressOfChapter(it.id, scope.user.id)
                "- Chapter ${it.number}, ${it.title}: ${progress.completedContents} of ${progress.totalContents} contents completed"
            }
            val skills = learner.skills(scope.user.id, courseId).entries.sortedBy { it.value }.take(30)
                .joinToString("\n") { (name, level) -> "- $name: ${learner.inWords(level)}" }.ifEmpty { "- none measured yet" }
            "Course ${courses.courseById(courseId).title}\n$chapters\nSkill levels:\n$skills"
        }
    }

    private class Submission(val assignmentId: UUID, val sha: String, val files: JsonNode, val time: java.time.OffsetDateTime)

    private val getMyCode: TutorTool = TutorTool(
        definition(
            "get_my_code", "The latest code the student who asks has submitted, with the test results they can see.", required = emptyList(),
            "assignment_id" to mapOf("type" to "string", "description" to "An id from list_contents; without it the latest submission"),
        ),
    ) { scope, arguments ->
        val open = accessible.contentIds(scope.user, scope.codeCourseIds)
        val wanted = arguments.id("assignment_id")
        val submission = jdbc.sql(
            """select assignment_id, commit_sha, files::text, submitted_at from ai.student_code
               where student_id = :student and assignment_id = any(:open::uuid[]) and (:wanted::uuid is null or assignment_id = :wanted::uuid)
               order by submitted_at desc limit 1""",
        ).param("student", scope.user.id).param("open", open.toSqlArray()).param("wanted", wanted).query { rs, _ ->
            Submission(rs.uuid("assignment_id"), rs.getString("commit_sha"), json.readTree(rs.getString("files")), rs.getObject("submitted_at", java.time.OffsetDateTime::class.java))
        }.optional().orElse(null) ?: throw ToolException("The student has not submitted any code here.")
        val name = contents.contentsByIds(listOf(submission.assignmentId)).firstOrNull()?.metadata?.name.orEmpty()
        val result = programming.visibleResult(scope.user.id, submission.assignmentId)?.let { result ->
            val tests = result.tests.joinToString("\n") { "- ${it.name}: ${if (it.passed) "passed" else "failed"}${it.message?.let { m -> " (${m.take(300)})" }.orEmpty()}" }
            "Result of commit ${result.commitSha.take(7)}: ${result.credits} of ${result.maxCredits} points\n" +
                if (result.buildFailed) "The build failed:\n${result.buildLog.orEmpty().takeLast(2000)}" else tests
        } ?: "There is no test result."
        // the result comes first, because long code is cut off
        val files = submission.files.properties().joinToString("\n\n") { (path, text) -> "File $path:\n${text.asString("")}" }
        "$name, commit ${submission.sha.take(7)} of ${submission.time}\n$result\n\n$files"
    }

    private val platformHelp = TutorTool(
        definition(
            "platform_help", "A page of the manual for students: how to use MEITREX itself. \"(topic x)\" in it refers to another page.", required = listOf("topic"),
            "topic" to mapOf("type" to "string", "enum" to help.topics, "description" to help.overview),
        ),
        detail = { it.path("topic").asString("").take(50) },
    ) { scope, arguments ->
        help.page(arguments.path("topic").asString(""), scope.courseId?.let(::listOf) ?: scope.courseIds) ?: throw ToolException("Topics: ${help.topics.joinToString()}")
    }

    private val all = listOf(searchMaterials, readSource, listContents, getMyProgress, getMyCode, platformHelp)

    private fun courseIdsOf(scope: ToolScope) = scope.courseIds.take(8)

    private fun Segment.place() = (if (isTimed) "${startSeconds!!.toClock()} to ${endSeconds!!.toClock()}" else "page ${position + 1}") + title?.let { ", $it" }.orEmpty()

    private fun JsonNode.id(field: String): UUID? = path(field).asString("").takeIf { it.isNotBlank() }?.let {
        runCatching { UUID.fromString(it.trim()) }.getOrNull() ?: throw ToolException("$field is not an id.")
    }

    companion object {
        const val TUTOR_TASK = "tutor"

        private fun definition(name: String, description: String, required: List<String>, vararg properties: Pair<String, Any>) = ToolDefinition(
            name, description, mapOf("type" to "object", "properties" to mapOf(*properties), "required" to required, "additionalProperties" to false),
        )
    }
}
