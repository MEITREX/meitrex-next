package de.unistuttgart.iste.meitrex.contracts.ai

import java.util.UUID

/** Wanted from the content module, so that the tutor can tell students what they have finished. The ai module works without it. */
interface CompletedContents {
    /** Those of [contentIds] that the user has completed successfully at least once. */
    fun completedBy(userId: UUID, contentIds: List<UUID>): Set<UUID>
}
