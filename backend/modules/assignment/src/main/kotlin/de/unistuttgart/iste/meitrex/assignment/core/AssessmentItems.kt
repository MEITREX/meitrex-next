package de.unistuttgart.iste.meitrex.assignment.core

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateSkillInput
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.platform.error.ResourceAlreadyExistsException
import org.springframework.stereotype.Component
import java.util.UUID

/** The items in the content module that stand for exercises and carry their skills. */
@Component
class AssessmentItems(private val contents: ContentApi) {
    fun idsOf(assessmentId: UUID): List<UUID> =
        (contents.contentsByIds(listOf(assessmentId)).firstOrNull() as? Assessment)?.items.orEmpty().map { it.id }

    fun create(assessmentId: UUID, input: ItemInput?): Item = contents.addItem(
        assessmentId,
        CreateItemInput(
            associatedSkills = input?.associatedSkills.orEmpty().map { CreateSkillInput(it.skillName, it.skillCategory, it.isCustomSkill) },
            associatedBloomLevels = input?.associatedBloomLevels.orEmpty(),
        ),
    )

    /** Without [input] the item stays as it is. */
    fun update(assessmentId: UUID, itemId: UUID, input: ItemInput?) {
        input?.let { contents.updateItem(assessmentId, it.copy(id = itemId)) }
    }

    /** Finds items for the new parts of an existing assignment, which already uses those in [used]. */
    fun finder(assessmentId: UUID, used: Collection<UUID>) = Finder(assessmentId, used.toMutableSet())

    inner class Finder(private val assessmentId: UUID, private val used: MutableSet<UUID>) {
        private val existing by lazy { idsOf(assessmentId).toSet() }

        /** The item [wanted] if the assessment has it, otherwise a new one. */
        fun find(wanted: UUID, input: ItemInput?): UUID {
            val id = if (wanted in existing) wanted.also { update(assessmentId, it, input) } else create(assessmentId, input).id
            if (!used.add(id)) throw ResourceAlreadyExistsException("Exercise", id)
            return id
        }
    }
}
