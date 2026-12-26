package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Flashcard
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardLearnedFeedback
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardProgressData
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSetProgress
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime
import java.util.UUID

private const val INITIAL_INTERVAL = 1

/** Spaced repetition: the interval of a card doubles with every success and halves with every failure, in whole days. */
fun nextInterval(current: Int, successful: Boolean, maximum: Int): Int =
    (if (successful) current.toLong() * 2 else current / 2L).coerceIn(1L, maximum.toLong()).toInt()

@Service
@Transactional
class LearningService(
    private val flashcards: FlashcardRepository,
    private val progress: FlashcardProgressRepository,
    private val setProgress: SetProgressRepository,
    private val availability: SetAvailability,
    private val settings: SettingsService,
    private val events: DomainEvents,
) {
    @Transactional(readOnly = true)
    fun dueFlashcards(courseId: UUID, user: LoggedInUser): List<Flashcard> {
        user.requireAccessToCourse(courseId)
        val due = flashcards.findDue(courseId, user.id, OffsetDateTime.now())
        val available = availability.availableTo(user, due.map { it.set }.distinct())
        return due.filter { it.set.id in available }.map { it.toDto() }
    }

    @Transactional(readOnly = true)
    fun progressOf(userId: UUID, flashcardIds: List<UUID>): Map<UUID, FlashcardProgressData> {
        val known = progress.findOfUser(userId, flashcardIds).associateBy { it.id.flashcardId }
        return flashcardIds.associateWith { known[it]?.toDto() ?: FlashcardProgressData(learningInterval = INITIAL_INTERVAL) }
    }

    fun logLearned(flashcardId: UUID, successful: Boolean, user: LoggedInUser): FlashcardLearnedFeedback {
        val set = flashcards.getOrThrow(flashcardId).set
        user.requireAccessToCourse(set.courseId)
        availability.requireAvailable(set, user)

        // the lock lets simultaneous reports of one user see each other, so that the end of a round is not missed
        setProgress.createIfMissing(set.id, user.id)
        val current = setProgress.getLocked(SetAndUser(set.id, user.id))
        val known = progress.findOfUser(user.id, set.flashcards.map { it.id }).associateBy { it.id.flashcardId }

        val now = OffsetDateTime.now()
        val interval = nextInterval(
            known[flashcardId]?.learningInterval ?: INITIAL_INTERVAL,
            successful,
            settings.get(MAXIMUM_INTERVAL, set.courseId),
        )
        val before = known[flashcardId]
        // a round can last for weeks: a card practised early in it may become due before the round ends
        val wasDue = before == null || !before.nextLearn.isAfter(now) || before.round == current.round && before.wasDue
        val learned = progress.save(
            FlashcardProgressEntity(CardAndUser(flashcardId, user.id), now, successful, interval, now.plusDays(interval.toLong()), current.round, wasDue),
        )

        val round = set.flashcards.mapNotNull { if (it.id == flashcardId) learned else known[it.id] }.filter { it.round == current.round }
        val correctness = round.count { it.lastSuccessful }.toDouble() / round.size
        if (round.size == set.flashcards.size && !settings.isReached(ROUNDS_PER_DAY, current.finishRound(now.toLocalDate()) - 1L)) {
            events.publish(
                ContentProgressedEvent(
                    userId = user.id,
                    contentId = set.id,
                    success = true,
                    correctness = correctness,
                    responses = round.map { ContentProgressedEvent.Response(it.id.flashcardId, if (it.lastSuccessful) 1f else 0f, it.wasDue) },
                    contentType = ContentProgressedEvent.ContentType.FLASHCARDS,
                ),
            )
        }
        return FlashcardLearnedFeedback(
            success = successful,
            nextLearnDate = learned.nextLearn,
            flashcardSetProgress = FlashcardSetProgress(round.size.toDouble() / set.flashcards.size, correctness),
        )
    }
}
