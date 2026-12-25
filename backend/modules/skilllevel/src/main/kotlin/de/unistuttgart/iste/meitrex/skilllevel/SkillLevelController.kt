package de.unistuttgart.iste.meitrex.skilllevel

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import de.unistuttgart.iste.meitrex.generated.dto.SkillAllUsersStats
import de.unistuttgart.iste.meitrex.generated.dto.SkillLevels
import de.unistuttgart.iste.meitrex.generated.dto.SkillValue
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.stereotype.Controller
import java.util.UUID

/** Shows users their own levels, and figures over all users that name nobody. */
@Controller
class SkillLevelController(private val service: SkillLevelService) {
    @BatchMapping
    fun skillLevels(skills: List<Skill>, @ContextValue currentUser: LoggedInUser): Map<Skill, SkillLevels> =
        skills.withValue(service.skillLevels(currentUser.id, skills.map { it.id }))

    @BatchMapping
    fun skillValue(skills: List<Skill>, @ContextValue currentUser: LoggedInUser): Map<Skill, SkillValue> =
        skills.withValue(service.skillValues(currentUser.id, skills.map { it.id }))

    @BatchMapping
    fun skillAllUsersStats(skills: List<Skill>): Map<Skill, SkillAllUsersStats> = skills.withValue(service.statistics(skills.map { it.id }))

    private fun <V> List<Skill>.withValue(byId: Map<UUID, V>): Map<Skill, V> = associateWith { byId.getValue(it.id) }
}
