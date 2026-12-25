package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.content.persistence.ContentRepository
import de.unistuttgart.iste.meitrex.content.persistence.SectionEntity
import de.unistuttgart.iste.meitrex.content.persistence.SectionRepository
import de.unistuttgart.iste.meitrex.content.persistence.StageEntity
import de.unistuttgart.iste.meitrex.content.persistence.StageRepository
import de.unistuttgart.iste.meitrex.generated.dto.CreateSectionInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateStageInput
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.Stage
import de.unistuttgart.iste.meitrex.generated.dto.UpdateStageInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
@Transactional
class SectionService(
    private val sections: SectionRepository,
    private val stages: StageRepository,
    private val contents: ContentRepository,
    private val jdbc: JdbcClient,
) {
    @Transactional(readOnly = true)
    fun ofChapters(chapterIds: List<UUID>): Map<UUID, List<Section>> =
        sections.findByChapters(chapterIds).groupBy({ it.chapterId }, { it.toDto(withItems = false) })

    @Transactional(readOnly = true)
    fun ofCourse(courseId: UUID): List<Section> = sections.findByCourseIdOrderByPosition(courseId).map { it.toDto(withItems = true) }

    @Transactional(readOnly = true)
    fun courseIdOf(sectionId: UUID): UUID = sections.courseIdOf(sectionId) ?: throw MeitrexNotFoundException("Section", sectionId)

    fun create(courseId: UUID, input: CreateSectionInput): Section {
        checkName(input.name)
        return sections.save(SectionEntity(courseId, input.chapterId, input.name, sections.nextPosition(input.chapterId))).toDto(withItems = false)
    }

    fun rename(sectionId: UUID, name: String): Section {
        checkName(name)
        return locked(sectionId).also { it.name = name }.toDto(withItems = false)
    }

    fun reorder(chapterId: UUID, sectionIds: List<UUID>) {
        val ofChapter = sections.findLockedByChapter(chapterId)
        if (sectionIds.size != ofChapter.size || sectionIds.toSet() != ofChapter.map { it.id }.toSet()) {
            throw InvalidInputException("The list must contain every section of the chapter exactly once")
        }
        ofChapter.forEach { it.position = sectionIds.indexOf(it.id) }
    }

    /** The contents of the section stay in the chapter. */
    fun delete(sectionId: UUID): UUID {
        deleteWhere("id", listOf(sectionId))
        return sectionId
    }

    fun deleteOfChapters(chapterIds: List<UUID>) = deleteWhere("chapter_id", chapterIds)

    fun deleteOfCourse(courseId: UUID) = deleteWhere("course_id", listOf(courseId))

    private fun deleteWhere(column: String, ids: List<UUID>) {
        if (ids.isNotEmpty()) jdbc.sql("delete from content.section where $column in (:ids)").param("ids", ids).update()
    }

    fun createStage(sectionId: UUID, input: CreateStageInput): Stage {
        val section = lockedWithChapter(sectionId)
        val stage = stages.save(StageEntity(section, position = section.stages.size))
        section.stages += stage
        fill(stage, input.requiredContents, input.optionalContents)
        return stage.toDto(withItems = false)
    }

    fun updateStage(sectionId: UUID, input: UpdateStageInput): Stage {
        val stage = lockedWithChapter(sectionId).stage(input.id)
        fill(stage, input.requiredContents, input.optionalContents)
        return stage.toDto(withItems = false)
    }

    fun deleteStage(sectionId: UUID, stageId: UUID): UUID {
        val section = locked(sectionId)
        val stage = section.stage(stageId)
        stage.contents.forEach { it.stage = null }
        section.stages.remove(stage)
        section.stages.sortedBy { it.position }.forEachIndexed { index, remaining -> remaining.position = index }
        return stageId
    }

    fun reorderStages(sectionId: UUID, stageIds: List<UUID>): Section {
        val section = locked(sectionId)
        if (stageIds.size != section.stages.size || stageIds.toSet() != section.stages.map { it.id }.toSet()) {
            throw InvalidInputException("The list must contain every stage of the section exactly once")
        }
        section.stages.forEach { it.position = stageIds.indexOf(it.id) }
        return section.toDto(withItems = false)
    }

    /**
     * Puts exactly these contents into the stage, in this order. Those in another stage of the chapter leave it; the
     * progress of students belongs to the content and moves along.
     */
    private fun fill(stage: StageEntity, required: List<UUID>, optional: List<UUID>) {
        val inChapter = contents.findLockedByChapter(stage.section.chapterId).associateBy { it.id!! }
        val wanted = (required + optional).distinct()
        checkInChapter(wanted, inChapter.keys, stage.section)
        val chosen = wanted.map { inChapter.getValue(it) }

        chosen.mapNotNull { it.stage }.filter { it.id != stage.id }.distinctBy { it.id }.forEach { previous ->
            previous.contents.removeAll(chosen)
            previous.contents.forEachIndexed { index, remaining -> remaining.stagePosition = index }
        }
        (stage.contents - chosen.toSet()).forEach { it.stage = null }
        chosen.forEachIndexed { index, content ->
            content.stage = stage
            content.stagePosition = index
            content.requiredInStage = content.id in required
        }
        stage.contents.clear()
        stage.contents.addAll(chosen)
    }

    private fun checkInChapter(wanted: List<UUID>, inChapter: Set<UUID>, section: SectionEntity) {
        val strangers = wanted - inChapter
        if (strangers.isEmpty()) return
        // names of other courses are none of the user's business
        val names = contents.findAllById(strangers).filter { it.courseId == section.courseId }.associate { it.id to "\"${it.name}\"" }
        throw InvalidInputException("A stage can only have contents of its own chapter, not ${strangers.joinToString { names[it] ?: it.toString() }}")
    }

    private fun SectionEntity.stage(stageId: UUID) = stages.find { it.id == stageId } ?: throw MeitrexNotFoundException("Stage", stageId)

    private fun locked(sectionId: UUID) = sections.findLocked(sectionId) ?: throw MeitrexNotFoundException("Section", sectionId)

    /** For changes that may reach into other sections. */
    private fun lockedWithChapter(sectionId: UUID): SectionEntity =
        sections.chapterIdOf(sectionId)?.let { sections.findLockedByChapter(it) }.orEmpty().find { it.id == sectionId }
            ?: throw MeitrexNotFoundException("Section", sectionId)

    private fun checkName(name: String) {
        if (name.length > 255) throw InvalidInputException("The name must not be longer than 255 characters")
    }
}
