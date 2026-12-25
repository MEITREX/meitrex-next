package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.ai.doubleOrNull
import de.unistuttgart.iste.meitrex.ai.ingestion.Segment
import de.unistuttgart.iste.meitrex.ai.time
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import de.unistuttgart.iste.meitrex.ai.uuid
import de.unistuttgart.iste.meitrex.ai.uuidOrNull
import de.unistuttgart.iste.meitrex.generated.dto.CitationVerdict
import de.unistuttgart.iste.meitrex.generated.dto.TutorStep
import de.unistuttgart.iste.meitrex.generated.dto.TutorStepState
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnError
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnStatus
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID

class Chat(
    val id: UUID, val userId: UUID, val courseId: UUID?, val title: String?, val legacy: Boolean, val summary: String?, val summaryUntil: Int,
    val createdAt: OffsetDateTime, val updatedAt: OffsetDateTime,
)

class Turn(
    val id: UUID, val chatId: UUID, val userId: UUID, val position: Int, val question: String, val answer: String?, val status: TutorTurnStatus,
    val error: TutorTurnError?, val steps: List<TutorStep>, val createdAt: OffsetDateTime, val isTruncated: Boolean,
)

/** What `[S<number>]` stands for in one chat. */
class ChatSource(
    val number: Int, val sourceId: UUID, val position: Int, val startSeconds: Double?, val endSeconds: Double?, val objectVersion: String?, val title: String?,
)

data class Citation(val number: Int, val claim: String, val quote: String, val verdict: CitationVerdict)

@Component
class ChatStore(private val jdbc: JdbcClient, private val json: JsonMapper) {
    fun chat(id: UUID): Chat? = jdbc.sql("select * from ai.chat where id = :id").param("id", id).query { rs, _ -> rs.toChat() }.optional().orElse(null)

    fun chats(userId: UUID, courseId: UUID?, limit: Int): List<Chat> = jdbc.sql(
        "select * from ai.chat where user_id = :user and not legacy and (:course::uuid is null or course_id = :course::uuid) order by updated_at desc limit :limit",
    ).param("user", userId).param("course", courseId).param("limit", limit).query { rs, _ -> rs.toChat() }.list()

    fun createChat(userId: UUID, courseId: UUID?, title: String): Chat {
        val id = UUID.randomUUID()
        jdbc.sql("insert into ai.chat (id, user_id, course_id, title) values (:id, :user, :course, :title)")
            .param("id", id).param("user", userId).param("course", courseId).param("title", title).update()
        return chat(id)!!
    }

    fun legacyChat(userId: UUID, courseId: UUID?): Chat {
        jdbc.sql("insert into ai.chat (id, user_id, course_id, legacy) values (:id, :user, :course, true) on conflict do nothing")
            .param("id", UUID.randomUUID()).param("user", userId).param("course", courseId).update()
        return jdbc.sql("select * from ai.chat where legacy and user_id = :user and course_id is not distinct from :course::uuid")
            .param("user", userId).param("course", courseId).query { rs, _ -> rs.toChat() }.single()
    }

    fun rename(id: UUID, title: String) {
        jdbc.sql("update ai.chat set title = :title where id = :id").param("title", title).param("id", id).update()
    }

    fun delete(id: UUID) {
        jdbc.sql("delete from ai.chat where id = :id").param("id", id).update()
    }

    fun setSummary(chatId: UUID, summary: String, until: Int) {
        jdbc.sql("update ai.chat set summary = :summary, summary_until = :until where id = :id")
            .param("summary", summary).param("until", until).param("id", chatId).update()
    }

    fun turn(id: UUID): Turn? = jdbc.sql("select * from ai.chat_turn where id = :id").param("id", id).query { rs, _ -> rs.toTurn() }.optional().orElse(null)

    fun turns(chatIds: Collection<UUID>): Map<UUID, List<Turn>> =
        jdbc.sql("select * from ai.chat_turn where chat_id = any(:ids::uuid[]) order by position").param("ids", chatIds.toSqlArray())
            .query { rs, _ -> rs.toTurn() }.list().groupBy { it.chatId }

    /** Null if another turn of the chat is running. */
    @Transactional
    fun startTurn(chat: Chat, question: String): Turn? {
        val id = UUID.randomUUID()
        try {
            jdbc.sql(
                """insert into ai.chat_turn (id, chat_id, user_id, position, question, status)
                   select :id, :chat, :user, coalesce(max(position), 0) + 1, :question, 'RUNNING' from ai.chat_turn where chat_id = :chat""",
            ).param("id", id).param("chat", chat.id).param("user", chat.userId).param("question", question.replace("\u0000", "")).update()
        } catch (_: DuplicateKeyException) {
            return null
        }
        jdbc.sql("update ai.chat set updated_at = now() where id = :id").param("id", chat.id).update()
        return turn(id)
    }

    /** Also tells whether the user has asked to stop, which matters if another process received the request. */
    fun heartbeat(turnId: UUID): Boolean =
        jdbc.sql("update ai.chat_turn set heartbeat_at = now() where id = :id returning stop_requested").param("id", turnId).query(Boolean::class.java).optional().orElse(true)

    fun requestStop(turnId: UUID) {
        jdbc.sql("update ai.chat_turn set stop_requested = true where id = :id and status = 'RUNNING'").param("id", turnId).update()
    }

    fun saveSteps(turnId: UUID, steps: List<StepRecord>) {
        jdbc.sql("update ai.chat_turn set steps = :steps::jsonb, heartbeat_at = now() where id = :id")
            .param("steps", json.writeValueAsString(steps).replace("\\u0000", "")).param("id", turnId).update()
    }

    /** False if the turn is gone or has ended already, because the process seemed to have died. */
    @Transactional
    fun finish(
        turnId: UUID, status: TutorTurnStatus, answer: String?, error: TutorTurnError?, category: String, citations: List<Citation>, isTruncated: Boolean = false,
    ): Boolean {
        val updated = jdbc.sql(
            """update ai.chat_turn set status = :status, answer = :answer, error = :error, category = :category, truncated = :truncated, finished_at = now()
               where id = :id and status = 'RUNNING'""",
        ).param("status", status.name).param("answer", answer?.replace("\u0000", "")?.ifBlank { null }).param("error", error?.name).param("category", category)
            .param("truncated", isTruncated).param("id", turnId).update()
        if (updated == 0) return false
        citations.forEachIndexed { index, citation ->
            jdbc.sql(
                """insert into ai.citation (turn_id, ordinal, number, claim, quote, verdict)
                   select id, :ordinal, :number, :claim, :quote, :verdict from ai.chat_turn where id = :turn""",
            ).param("turn", turnId).param("ordinal", index).param("number", citation.number).param("claim", citation.claim).param("quote", citation.quote)
                .param("verdict", citation.verdict.name).update()
        }
        return true
    }

    fun setVerdicts(turnId: UUID, citations: List<Citation>) = citations.forEachIndexed { index, citation ->
        jdbc.sql("update ai.citation set verdict = :verdict where turn_id = :turn and ordinal = :ordinal")
            .param("verdict", citation.verdict.name).param("turn", turnId).param("ordinal", index).update()
    }

    fun citations(turnIds: Collection<UUID>): Map<UUID, List<Citation>> =
        jdbc.sql("select * from ai.citation where turn_id = any(:ids::uuid[]) order by ordinal").param("ids", turnIds.toSqlArray()).query { rs, _ ->
            rs.uuid("turn_id") to Citation(rs.getInt("number"), rs.getString("claim"), rs.getString("quote"), CitationVerdict.valueOf(rs.getString("verdict")))
        }.list().groupBy({ it.first }, { it.second })

    /** The number of a segment in this chat; a new one if the tutor sees it for the first time. */
    fun register(chatId: UUID, segment: Segment, objectVersion: String?): Int {
        jdbc.sql(
            """insert into ai.chat_source (chat_id, number, source_id, position, start_seconds, end_seconds, object_version, title)
               select :chat, coalesce(max(number), 0) + 1, :source, :position, :start, :end, :version, :title from ai.chat_source where chat_id = :chat
               on conflict (chat_id, source_id, position, object_version) do nothing""",
        ).param("chat", chatId).param("source", segment.sourceId).param("position", segment.position).param("start", segment.startSeconds)
            .param("end", segment.endSeconds).param("version", objectVersion).param("title", segment.title).update()
        return jdbc.sql(
            "select number from ai.chat_source where chat_id = :chat and source_id = :source and position = :position and object_version is not distinct from :version",
        ).param("chat", chatId).param("source", segment.sourceId).param("position", segment.position).param("version", objectVersion).query(Int::class.java).single()
    }

    fun sources(chatIds: Collection<UUID>): Map<UUID, Map<Int, ChatSource>> =
        jdbc.sql("select * from ai.chat_source where chat_id = any(:ids::uuid[])").param("ids", chatIds.toSqlArray()).query { rs, _ ->
            rs.uuid("chat_id") to ChatSource(
                rs.getInt("number"), rs.uuid("source_id"), rs.getInt("position"), rs.doubleOrNull("start_seconds"), rs.doubleOrNull("end_seconds"),
                rs.getString("object_version"), rs.getString("title"),
            )
        }.list().groupBy({ it.first }, { it.second }).mapValues { (_, sources) -> sources.associateBy { it.number } }

    /** Not counting one whose process has died, see [failAbandoned]. */
    fun hasRunningTurn(userId: UUID): Boolean =
        jdbc.sql("select exists(select 1 from ai.chat_turn where user_id = :user and status = 'RUNNING' and heartbeat_at > now() - interval '30 seconds')")
            .param("user", userId).query(Boolean::class.java).single()

    /** Ends turns whose process has died. */
    fun failAbandoned(): Int = jdbc.sql(
        "update ai.chat_turn set status = 'FAILED', error = 'INTERRUPTED', finished_at = now() where status = 'RUNNING' and heartbeat_at < now() - interval '30 seconds'",
    ).update()

    private fun ResultSet.toChat() = Chat(
        uuid("id"), uuid("user_id"), uuidOrNull("course_id"), getString("title"), getBoolean("legacy"), getString("summary"), getInt("summary_until"),
        time("created_at"), time("updated_at"),
    )

    private fun ResultSet.toTurn() = Turn(
        uuid("id"), uuid("chat_id"), uuid("user_id"), getInt("position"), getString("question"), getString("answer"), TutorTurnStatus.valueOf(getString("status")),
        getString("error")?.let { TutorTurnError.valueOf(it) },
        json.readTree(getString("steps")).values().map {
            TutorStep(it.path("id").asString(""), it.path("tool").asString(""), it.get("detail")?.takeIf { d -> d.isString }?.asString(), TutorStepState.valueOf(it.path("state").asString("DONE")))
        },
        time("created_at"), getBoolean("truncated"),
    )

}

/** One tool call as it is stored: only the length of its result, which can be the student's own code. */
class StepRecord(val id: String, val tool: String, val detail: String?, val state: TutorStepState, val characters: Int, val millis: Long)
