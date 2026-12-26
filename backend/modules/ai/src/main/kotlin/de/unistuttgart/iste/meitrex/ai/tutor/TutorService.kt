package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.ai.AiFeatures
import de.unistuttgart.iste.meitrex.ai.AiProperties
import de.unistuttgart.iste.meitrex.ai.AiSettings
import de.unistuttgart.iste.meitrex.ai.assist.ProactiveFeedbackStore
import de.unistuttgart.iste.meitrex.ai.llm.Activity
import de.unistuttgart.iste.meitrex.ai.llm.Limits
import de.unistuttgart.iste.meitrex.ai.search.AccessibleSources
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.DocumentSource
import de.unistuttgart.iste.meitrex.generated.dto.LectureQuestionResponse
import de.unistuttgart.iste.meitrex.generated.dto.StartTutorTurnInput
import de.unistuttgart.iste.meitrex.generated.dto.TutorChat
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurn
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnEvent
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnSnapshot
import de.unistuttgart.iste.meitrex.generated.dto.TutorTurnStatus
import de.unistuttgart.iste.meitrex.generated.dto.VideoSource
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.LimitReachedException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import reactor.core.publisher.Flux
import java.time.Duration
import java.util.Optional
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Service
class TutorService(
    private val chats: ChatStore,
    private val runner: TurnRunner,
    private val live: LiveTurns,
    private val views: TutorViews,
    private val features: AiFeatures,
    private val accessible: AccessibleSources,
    private val limits: Limits,
    private val feedback: ProactiveFeedbackStore,
    private val links: LinkFilters,
    private val properties: AiProperties,
    private val settings: SettingsService,
) {
    private val slots = TurnSlots { settings.get(AiSettings.CONCURRENT_ANSWERS) }

    fun chats(user: LoggedInUser, courseId: UUID?, first: Int, withTurns: Boolean): List<TutorChat> =
        views.chats(user, chats.chats(user.id, courseId, first.coerceIn(1, 100)), withTurns)

    fun chat(user: LoggedInUser, id: UUID): TutorChat? = ownChat(user, id)?.let { views.chats(user, listOf(it), withTurns = true).single() }

    fun rename(user: LoggedInUser, id: UUID, title: String): TutorChat {
        requireChat(user, id)
        chats.rename(id, title.trim())
        return chat(user, id)!!
    }

    fun delete(user: LoggedInUser, id: UUID): UUID {
        val chat = requireChat(user, id)
        chats.turns(listOf(chat.id))[chat.id].orEmpty().filter { it.status == TutorTurnStatus.RUNNING }.forEach { live[it.id]?.cancel?.cancel() }
        chats.delete(id)
        return id
    }

    fun start(user: LoggedInUser, input: StartTutorTurnInput): TutorTurn {
        val question = input.question.trim().ifEmpty { throw InvalidInputException("The question is empty.") }
        val existing = input.chatId?.let { requireChat(user, it) }
        val courseId = if (existing != null) existing.courseId else input.courseId
        requireTutor(user, courseId)
        return inSlot(user, courseId) { release ->
            val (activity, chat, turn) = admit(user, courseId, question) { existing ?: chats.createChat(user.id, courseId, question.lineSequence().first().take(80)) }
            // last, because then the slot belongs to the turn
            views.turn(user, chat, turn).also { runner.start(user, chat, turn) { release(); limits.settle(activity) } }
        }
    }

    fun stop(user: LoggedInUser, turnId: UUID): TutorTurn {
        val turn = requireTurn(user, turnId)
        chats.requestStop(turn.id)
        live[turn.id]?.let { running ->
            running.cancel.cancel()
            runCatching { return running.finished.get(5, TimeUnit.SECONDS) }
        }
        return views.turn(user, chats.chat(turn.chatId)!!, requireTurn(user, turnId))
    }

    fun events(user: LoggedInUser, turnId: UUID): Flux<TutorTurnEvent> {
        val turn = requireTurn(user, turnId)
        live[turnId]?.let { return it.events() }
        // finished some time ago, or run by another process: then this subscription sees the result when it is there
        val chat = chats.chat(turn.chatId) ?: throw MeitrexNotFoundException("Turn", turnId)
        return Flux.interval(Duration.ZERO, Duration.ofSeconds(1))
            .map { Optional.ofNullable(chats.turn(turnId)) }
            .takeWhile { it.isPresent } // the user may delete the chat
            .map { it.get() }
            .distinctUntilChanged { it.status to it.steps.size }
            .map<TutorTurnEvent> { TutorTurnSnapshot(0, views.turn(user, chat, it), it.answer.orEmpty()) }
            .takeUntil { (it as TutorTurnSnapshot).turn.status != TutorTurnStatus.RUNNING }
    }

    /** The mutation from before there were chats: asks in a hidden chat and waits for the answer. */
    fun sendMessage(user: LoggedInUser, userInput: String, courseId: UUID?): LectureQuestionResponse {
        // former clients poll with this text; it must cost nothing
        if (userInput.trim().equals("proactivefeedback", ignoreCase = true)) {
            return LectureQuestionResponse(feedback.takeLatest(user.id)?.feedbackText ?: "No proactive feedback available at the moment.", emptyList())
        }
        val question = userInput.trim().ifEmpty { throw InvalidInputException("The question is empty.") }.take(8000)
        requireTutor(user, courseId)
        val running = inSlot(user, courseId) { release ->
            val (activity, chat, turn) = admit(user, courseId, question) { chats.legacyChat(user.id, courseId) }
            runner.start(user, chat, turn) { release(); limits.settle(activity) }
        }
        val turn = try {
            running.finished.get(properties.timeouts.turn.toSeconds() + 10, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            null
        }
        val answer = turn?.answer ?: return LectureQuestionResponse("The tutor cannot answer at the moment. Please try again later.", emptyList())
        val cited = turn.citations.mapNotNull { it.source }.distinctBy { it.mediaRecordId to (it.pageNumber ?: it.startSeconds) }.map { source ->
            source.pageNumber?.let { DocumentSource(source.mediaRecordId, it - 1) } ?: VideoSource(source.mediaRecordId, source.startSeconds ?: 0.0)
        }
        // again, because what stood on both sides of a citation is together now
        return LectureQuestionResponse(links.clean(Citations.strip(answer)), cited)
    }

    @Scheduled(fixedDelayString = "PT30S")
    fun failAbandonedTurns() {
        if (properties.background) chats.failAbandoned()
    }

    private fun requireTutor(user: LoggedInUser, courseId: UUID?) {
        courseId?.let { user.requireAccessToCourse(it) }
        if (!features.tutor(courseId)) throw FeatureDisabledException("The AI tutor", "AI_DISABLED")
        if (courseId == null && accessible.courseIds(user, null).none { features.tutor(it) }) {
            throw InvalidInputException("The tutor is for members of a course that uses it. Join such a course first.", "NO_COURSE_WITH_TUTOR")
        }
    }

    private fun admit(user: LoggedInUser, courseId: UUID?, question: String, chat: () -> Chat): Triple<UUID, Chat, Turn> = limits.admit(user.id, Activity.TURN, courseId) { activity ->
        if (chats.hasRunningTurn(user.id)) throw alreadyRunning()
        val current = chat()
        Triple(activity, current, chats.startTurn(current, question) ?: throw alreadyRunning())
    }

    private fun alreadyRunning() = InvalidInputException("The tutor is still answering. Wait for it or stop it.", "TURN_RUNNING")

    /** [block] hands the release of the slot on to the turn it starts; if it fails, the slot is free again at once. */
    private fun <T> inSlot(user: LoggedInUser, courseId: UUID?, block: (release: () -> Unit) -> T): T {
        val release = slots.take(user.id, courseId, properties.timeouts.place) { throw alreadyRunning() }
            ?: throw LimitReachedException("The tutor is very busy. Try again in a moment.", "AI_BUSY")
        try {
            return block(release)
        } catch (e: Exception) {
            release()
            throw e
        }
    }

    private fun ownChat(user: LoggedInUser, id: UUID): Chat? = chats.chat(id)?.takeIf { it.userId == user.id && !it.legacy }
    private fun requireChat(user: LoggedInUser, id: UUID): Chat = ownChat(user, id) ?: throw MeitrexNotFoundException("Chat", id)
    private fun requireTurn(user: LoggedInUser, id: UUID): Turn = chats.turn(id)?.takeIf { it.userId == user.id } ?: throw MeitrexNotFoundException("Turn", id)
}
