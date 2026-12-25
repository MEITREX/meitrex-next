package de.unistuttgart.iste.meitrex.programming.exercise

import de.unistuttgart.iste.meitrex.generated.dto.BuildStatus
import de.unistuttgart.iste.meitrex.programming.afterCommit
import de.unistuttgart.iste.meitrex.programming.build.SubmissionRow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import org.springframework.stereotype.Component
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import java.util.UUID

/** Tells subscribers of this replica about builds. Clients also poll while a build is open, so a lost message costs only time. */
@Component
class BuildStatusStream(private val submissions: SubmissionStore) {
    private class Message(val row: SubmissionRow, val queuePositions: Map<UUID, Int>)

    private val sink = Sinks.many().multicast().directBestEffort<Message>()

    fun changed(submissionId: UUID) = afterCommit {
        if (sink.currentSubscriberCount() > 0) Thread.startVirtualThread { send(submissionId) }
    }

    /** Reads the state when it sends it, so messages that overtake each other do no harm. */
    @Synchronized
    private fun send(submissionId: UUID) {
        val row = submissions.byId(submissionId) ?: return
        sink.tryEmitNext(Message(row, submissions.queuePositions(listOf(submissionId))))
    }

    fun ofParticipation(participationId: UUID, isStaff: Boolean): Flux<BuildStatus> = of(isStaff) { it.participationId == participationId }

    /** For staff only: has all participants, template and solution. */
    fun ofExercise(exerciseId: UUID): Flux<BuildStatus> = of(isStaff = true) { it.exerciseId == exerciseId }

    private fun of(isStaff: Boolean, concerns: (SubmissionRow) -> Boolean) =
        sink.asFlux().filter { concerns(it.row) }.map { it.row.toStatus(it.queuePositions, isStaff) }
}

fun SubmissionRow.toStatus(queuePositions: Map<UUID, Int>, isStaff: Boolean) = BuildStatus(
    submissionId = id,
    repositoryId = repositoryId,
    state = state,
    phase = phase,
    queuePosition = queuePositions[id],
    queuedAt = queuedAt,
    startedAt = startedAt,
    finishedAt = finishedAt,
    error = error.takeIf { isStaff },
)
