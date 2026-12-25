package de.unistuttgart.iste.meitrex.contracts.skilllevel

import de.unistuttgart.iste.meitrex.generated.dto.SkillLevels
import java.util.UUID

/** Implemented by the skilllevel module. */
interface SkillLevelApi {
    fun skillLevels(userId: UUID, skillIds: List<UUID>): Map<UUID, SkillLevels>
}
