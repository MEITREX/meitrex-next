package de.unistuttgart.iste.meitrex.content.service

import de.unistuttgart.iste.meitrex.content.persistence.ContentEntity
import de.unistuttgart.iste.meitrex.content.persistence.ContentRepository
import de.unistuttgart.iste.meitrex.content.persistence.ItemEntity
import de.unistuttgart.iste.meitrex.content.persistence.ItemRepository
import de.unistuttgart.iste.meitrex.content.persistence.SkillEntity
import de.unistuttgart.iste.meitrex.content.persistence.SkillRepository
import de.unistuttgart.iste.meitrex.content.persistence.SkillUse
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.SkillEntityChangedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentMetadataInput
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateContentMetadataInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateMediaContentInput
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import de.unistuttgart.iste.meitrex.generated.dto.SkillInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateContentMetadataInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateMediaContentInput
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.findAllInOrder
import de.unistuttgart.iste.meitrex.platform.persistence.getAllInOrder
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Contents with their items and skills. Loading items costs extra queries, so reading functions do it on request only;
 * GraphQL answers get them from the resolver of `items`.
 */
@Service
@Transactional
class ContentService(
    private val contents: ContentRepository,
    private val items: ItemRepository,
    private val skills: SkillRepository,
    private val courses: CourseApi,
    private val events: DomainEvents,
    private val jdbc: JdbcClient,
) {
    // --- reading ---

    /** In the order of [ids], null where there is no such content. */
    @Transactional(readOnly = true)
    fun find(ids: List<UUID>, withItems: Boolean = false): List<Content?> = contents.findAllInOrder(ids).map { it?.toDto(withItems) }

    /** In the order of [ids]; throws if one is missing. */
    @Transactional(readOnly = true)
    fun get(ids: List<UUID>): List<Content> = contents.getAllInOrder(ids).map { it.toDto(withItems = false) }

    @Transactional(readOnly = true)
    fun ofCourses(courseIds: List<UUID>, withItems: Boolean = false): Map<UUID, List<Content>> =
        contents.findByCourses(courseIds).groupBy({ it.courseId }, { it.toDto(withItems) })

    @Transactional(readOnly = true)
    fun ofChapters(chapterIds: List<UUID>, withItems: Boolean = false): Map<UUID, List<Content>> =
        contents.findByChapters(chapterIds).groupBy({ it.chapterId }, { it.toDto(withItems) })

    @Transactional(readOnly = true)
    fun outsideOfSections(chapterIds: List<UUID>): Map<UUID, List<Content>> =
        contents.findByChapters(chapterIds).filter { it.stage == null }.groupBy({ it.chapterId }, { it.toDto(withItems = false) })

    @Transactional(readOnly = true)
    fun courseIdOf(contentId: UUID): UUID = contents.courseIdOf(contentId) ?: throw notFound(contentId)

    @Transactional(readOnly = true)
    fun itemsByIds(ids: List<UUID>): List<Item> = items.findAllInOrder(ids).mapNotNull { it?.toDto() }

    @Transactional(readOnly = true)
    fun itemsOf(contentIds: List<UUID>): Map<UUID, List<Item>> =
        items.findByContents(contentIds).groupBy({ it.content.id!! }, { it.toDto() })

    @Transactional(readOnly = true)
    fun contentIdsOfItems(itemIds: List<UUID>): Map<UUID, UUID> = items.contentsOf(itemIds).associate { it.itemId to it.contentId }

    @Transactional(readOnly = true)
    fun skillsOfCourses(courseIds: List<UUID>): Map<UUID, List<Skill>> = skills.usedInCourses(courseIds).toDtos()

    @Transactional(readOnly = true)
    fun skillsOfChapters(chapterIds: List<UUID>): Map<UUID, List<Skill>> = skills.usedInChapters(chapterIds).toDtos()

    private fun List<SkillUse>.toDtos(): Map<UUID, List<Skill>> =
        sortedWith(compareBy({ it.skill.category }, { it.skill.name })).groupBy({ it.usedIn }, { it.skill.toDto() })

    // --- creating ---

    fun createMediaContent(courseId: UUID, input: CreateMediaContentInput): MediaContent {
        if (input.metadata.type != ContentType.MEDIA) throw InvalidInputException("Media content must have type MEDIA")
        return create(newContent(courseId, input.metadata)) as MediaContent
    }

    fun createAssessment(courseId: UUID, input: CreateAssessmentInput): Assessment {
        if (input.metadata.type == ContentType.MEDIA) throw InvalidInputException("MEDIA is not a valid content type for an assessment")
        val content = newContent(courseId, input.metadata)
        content.apply(input.assessmentMetadata)
        val courseSkills = CourseSkills(courseId)
        input.items.orEmpty().forEach { content.add(it.toItemInput(), courseSkills) }
        return create(content) as Assessment
    }

    private fun newContent(courseId: UUID, metadata: CreateContentMetadataInput): ContentEntity {
        checkNameAndTags(metadata.name, metadata.tagNames)
        checkChapter(metadata.chapterId, courseId)
        return ContentEntity(
            metadata.type, courseId, metadata.chapterId, metadata.name, metadata.suggestedDate, metadata.rewardPoints, metadata.tagNames,
        )
    }

    private fun create(content: ContentEntity): Content {
        contents.save(content)
        events.publish(ContentChangeEvent(listOf(content.id!!), CrudOperation.CREATE))
        return content.toDto(withItems = true)
    }

    // --- changing ---

    fun updateMediaContent(contentId: UUID, input: UpdateMediaContentInput): MediaContent {
        val content = locked(contentId)
        if (content.type != ContentType.MEDIA) throw InvalidInputException("Content with id $contentId is not a media content")
        content.apply(input.metadata)
        return content.toDto(withItems = false) as MediaContent
    }

    /** Without a list of items the assessment keeps its items; otherwise the list replaces them. */
    fun updateAssessment(contentId: UUID, input: UpdateAssessmentInput): Assessment {
        val content = lockedAssessment(contentId)
        content.apply(input.metadata)
        content.apply(input.assessmentMetadata)
        input.items?.let { wanted ->
            val keep = wanted.mapNotNull { it.id }.toSet()
            (keep - content.items.map { it.id!! }.toSet()).firstOrNull()?.let { throw MeitrexNotFoundException("Item", it) }
            content.items.removeIf { it.id !in keep }
            val courseSkills = CourseSkills(content.courseId)
            wanted.forEachIndexed { index, item ->
                val entity = content.items.find { item.id != null && it.id == item.id }?.also { it.apply(item, courseSkills) }
                    ?: content.add(item, courseSkills)
                entity.position = index
            }
            contents.flush()
            content.items.sortBy { it.position }
        }
        return content.toDto(withItems = true) as Assessment
    }

    fun addTag(contentId: UUID, tag: String?): Content {
        if (tag.isNullOrBlank()) throw InvalidInputException("A tag must not be empty")
        val content = locked(contentId)
        checkNameAndTags(content.name, listOf(tag))
        content.tags = (content.tags + tag).distinct()
        return content.toDto(withItems = false)
    }

    fun removeTag(contentId: UUID, tag: String?): Content {
        val content = locked(contentId)
        content.tags = content.tags.filter { it != tag }
        return content.toDto(withItems = false)
    }

    fun addItem(assessmentId: UUID, input: CreateItemInput): Item {
        val content = lockedAssessment(assessmentId)
        return items.save(content.add(input.toItemInput(), CourseSkills(content.courseId))).toDto()
    }

    /** An item without id is a new one. */
    fun updateItem(assessmentId: UUID, input: ItemInput): Item {
        val content = lockedAssessment(assessmentId)
        val courseSkills = CourseSkills(content.courseId)
        if (input.id == null) return items.save(content.add(input, courseSkills)).toDto()
        val item = content.items.find { it.id == input.id } ?: throw MeitrexNotFoundException("Item", input.id)
        item.apply(input, courseSkills)
        return item.toDto()
    }

    private fun ContentEntity.apply(metadata: UpdateContentMetadataInput) {
        checkNameAndTags(metadata.name, metadata.tagNames)
        name = metadata.name
        suggestedDate = metadata.suggestedDate
        rewardPoints = metadata.rewardPoints
        tags = metadata.tagNames
        if (metadata.chapterId != chapterId) {
            checkChapter(metadata.chapterId, courseId)
            chapterId = metadata.chapterId
            stage = null // stages hold contents of their own chapter only
            events.publish(ContentChangeEvent(listOf(id!!), CrudOperation.UPDATE))
        }
    }

    private fun ContentEntity.apply(metadata: AssessmentMetadataInput) {
        skillPoints = metadata.skillPoints
        skillTypes = metadata.skillTypes.distinct()
        initialLearningInterval = metadata.initialLearningInterval
    }

    private fun ContentEntity.add(input: ItemInput, courseSkills: CourseSkills): ItemEntity {
        val item = ItemEntity(this, position = (items.maxOfOrNull { it.position } ?: -1) + 1)
        item.apply(input, courseSkills)
        items += item
        return item
    }

    private fun ItemEntity.apply(input: ItemInput, courseSkills: CourseSkills) {
        bloomLevels = input.associatedBloomLevels.distinct()
        val wanted = input.associatedSkills.map { courseSkills.findOrCreate(it) }.toSet()
        skills.retainAll(wanted)
        skills.addAll(wanted)
    }

    private fun CreateItemInput.toItemInput() = ItemInput(
        associatedSkills = associatedSkills.map { SkillInput(null, it.skillName, it.skillCategory, it.isCustomSkill ?: false) },
        associatedBloomLevels = associatedBloomLevels,
    )

    /**
     * One course has each skill once, so that a student's level in it covers all assessments. Skills of another course
     * are not shared: an id from there leads to a skill of the same name in this course.
     */
    private inner class CourseSkills(private val courseId: UUID) {
        private val known by lazy {
            lockSkills(courseId)
            skills.findByCourseId(courseId).toMutableList()
        }

        fun findOrCreate(input: SkillInput): SkillEntity =
            known.find { input.id != null && it.id == input.id }
                ?: known.find {
                    it.custom == input.isCustomSkill &&
                        it.name.equals(input.skillName, ignoreCase = true) &&
                        it.category.equals(input.skillCategory, ignoreCase = true)
                }
                ?: create(input)

        private fun create(input: SkillInput): SkillEntity {
            val skill = skills.save(SkillEntity(courseId, input.skillName, input.skillCategory, input.isCustomSkill))
            known += skill
            events.publish(SkillEntityChangedEvent(skill.id!!, skill.name, skill.category, CrudOperation.CREATE))
            return skill
        }
    }

    /**
     * Until commit, nobody else adds or removes skills of the course. Otherwise two assessments saved at once would each
     * create the same new skill, and a skill could be deleted as unused while an item starts using it.
     */
    private fun lockSkills(courseId: UUID) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "content.skill $courseId").query { _ -> }
    }

    // --- deleting: the database cascades to items and progress ---

    fun delete(contentId: UUID): UUID {
        deleteWhere("id", listOf(contentId))
        return contentId
    }

    fun deleteOfChapters(chapterIds: List<UUID>) = deleteWhere("chapter_id", chapterIds)

    fun deleteOfCourse(courseId: UUID) = deleteWhere("course_id", listOf(courseId))

    private fun deleteWhere(column: String, ids: List<UUID>) {
        if (ids.isEmpty()) return
        val deleted = jdbc.sql("delete from content.content where $column in (:ids) returning id, course_id")
            .param("ids", ids)
            .query { row, _ -> row.getObject("id", UUID::class.java) to row.getObject("course_id", UUID::class.java) }
            .list()
        if (deleted.isEmpty()) return // a repeated event, or another listener was faster
        deleteUnusedSkills(deleted.map { it.second }.distinct())
        events.publish(ContentChangeEvent(deleted.map { it.first }, CrudOperation.DELETE))
    }

    fun deleteItem(itemId: UUID) {
        val courseIds = jdbc.sql(
            "delete from content.item i using content.content c where i.content_id = c.id and i.id = :id returning c.course_id",
        ).param("id", itemId).query { row, _ -> row.getObject(1, UUID::class.java) }.list()
        deleteUnusedSkills(courseIds)
    }

    private fun deleteUnusedSkills(courseIds: List<UUID>) {
        if (courseIds.isEmpty()) return
        courseIds.sorted().forEach { lockSkills(it) }
        jdbc.sql(
            """delete from content.skill s where s.course_id in (:courseIds)
               and not exists (select 1 from content.item_skill i where i.skill_id = s.id) returning id, name, category""",
        ).param("courseIds", courseIds).query { row, _ ->
            SkillEntityChangedEvent(row.getObject("id", UUID::class.java), row.getString("name"), row.getString("category"), CrudOperation.DELETE)
        }.list().forEach { events.publish(it) }
    }

    // --- checks ---

    private fun locked(contentId: UUID) = contents.findLocked(contentId) ?: throw notFound(contentId)

    private fun lockedAssessment(contentId: UUID): ContentEntity {
        val content = locked(contentId)
        if (content.type == ContentType.MEDIA) throw InvalidInputException("Content with id $contentId is not an assessment")
        return content
    }

    private fun checkNameAndTags(name: String, tags: List<String>) {
        if (name.length > MAX_LENGTH) throw InvalidInputException("The name must not be longer than $MAX_LENGTH characters")
        if (tags.any { it.length > MAX_LENGTH }) throw InvalidInputException("Tags must not be longer than $MAX_LENGTH characters")
        if (tags.distinct().size != tags.size) throw InvalidInputException("Tags must not contain duplicates")
    }

    private fun checkChapter(chapterId: UUID, courseId: UUID) {
        if (courses.courseIdOfChapter(chapterId) != courseId) throw InvalidInputException("The chapter belongs to another course")
    }

    private fun notFound(contentId: UUID) = MeitrexNotFoundException("Content", contentId)

    private companion object {
        const val MAX_LENGTH = 255
    }
}
