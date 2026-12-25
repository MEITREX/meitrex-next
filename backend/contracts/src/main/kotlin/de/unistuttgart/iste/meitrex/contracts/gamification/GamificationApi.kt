package de.unistuttgart.iste.meitrex.contracts.gamification

import de.unistuttgart.iste.meitrex.contracts.event.HexadPlayerType
import java.util.UUID

/** Implemented by the gamification module. */
interface GamificationApi {
    /**
     * The strongest type of the user, or two if they are equally strong. Empty if there are more, if the user has not
     * answered the player type survey, or if gamification is switched off.
     */
    fun playerTypes(userId: UUID): Set<HexadPlayerType>
}
