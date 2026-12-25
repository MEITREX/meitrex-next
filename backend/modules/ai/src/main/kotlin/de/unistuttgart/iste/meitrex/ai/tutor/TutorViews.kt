package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.ai.ingestion.SourceStore
import de.unistuttgart.iste.meitrex.ai.search.AccessibleSources
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.generated.dto.TutorChat
import de.unistuttgart.iste.meitrex.generated.dto.TutorCitation
import de.unistuttgart.iste.meitrex.generated.dto.TutorSource
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurn
import org.springframework.stereotype.Component

/** What users see of their chats. Sources they can no longer open are left out, quotes included. */
@Component
class TutorViews(private val chats: ChatStore, private val accessible: AccessibleSources, private val sources: SourceStore, private val media: MediaApi, private val contents: ContentApi) {
    fun turn(user: LoggedInUser, chat: Chat, turn: Turn): TutorTurn = turns(user, listOf(chat), listOf(turn)).single()

    fun chats(user: LoggedInUser, chatRows: List<Chat>, withTurns: Boolean): List<TutorChat> {
        val turns = if (withTurns) turns(user, chatRows, chats.turns(chatRows.map { it.id }).values.flatten()).groupBy { it.chatId } else emptyMap()
        return chatRows.map { TutorChat(it.id, it.courseId, it.title, it.createdAt, it.updatedAt, turns[it.id].orEmpty()) }
    }

    private fun turns(user: LoggedInUser, chatRows: List<Chat>, turns: List<Turn>): List<TutorTurn> {
        val citations = chats.citations(turns.map { it.id })
        val views = if (citations.isEmpty()) emptyMap() else sourceViews(user, chatRows)
        return turns.map { turn ->
            val cited = citations[turn.id].orEmpty().mapIndexed { index, citation ->
                TutorCitation(index, citation.number, citation.claim, views[turn.chatId]?.get(citation.number)?.copy(quote = citation.quote), citation.verdict)
            }
            TutorTurn(turn.id, turn.chatId, turn.question, turn.answer, turn.status, turn.error, turn.steps, cited, turn.createdAt, turn.isTruncated)
        }
    }

    private fun sourceViews(user: LoggedInUser, chatRows: List<Chat>): Map<java.util.UUID, Map<Int, TutorSource>> {
        val registered = chats.sources(chatRows.map { it.id })
        val open = accessible.forUser(user, chatRows.map { it.courseId }.takeIf { null !in it }?.filterNotNull())
        val ids = registered.values.flatMap { it.values }.map { it.sourceId }.distinct().filter { it in open.recordIds }
        val names = media.mediaRecordsByIds(ids).associate { it.id to it.name }
        val current = sources.sources(ids)
        val contentIds = names.keys.associateWith { open.contentsOfRecord.getValue(it).first() }
        val courseIds = contents.contentsByIds(contentIds.values.distinct()).associate { it.id to it.metadata.courseId }
        return registered.mapValues { (_, byNumber) ->
            byNumber.filterValues { it.sourceId in names }.mapValues { (_, source) ->
                val contentId = contentIds.getValue(source.sourceId)
                TutorSource(
                    mediaRecordId = source.sourceId,
                    contentId = contentId,
                    courseId = courseIds[contentId],
                    mediaRecordName = names.getValue(source.sourceId),
                    title = source.title,
                    quote = "",
                    pageNumber = if (source.startSeconds == null) source.position + 1 else null,
                    startSeconds = source.startSeconds,
                    endSeconds = source.endSeconds,
                    documentChanged = current[source.sourceId]?.objectVersion != source.objectVersion,
                )
            }
        }
    }
}
