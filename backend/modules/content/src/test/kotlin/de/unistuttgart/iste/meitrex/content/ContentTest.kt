package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.content.persistence.ContentRepository
import de.unistuttgart.iste.meitrex.content.persistence.ItemRepository
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ChapterChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.SkillEntityChangedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.SkillInput
import de.unistuttgart.iste.meitrex.generated.dto.SkillType
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors

class ContentTest(
    @Autowired val contents: ContentRepository,
    @Autowired val items: ItemRepository,
    @Autowired val events: DomainEvents,
    @Autowired val jdbc: JdbcTemplate,
) : ContentModuleTest() {
    private fun assessment(id: UUID) = contentApi.contentsByIds(listOf(id)).single() as Assessment

    private fun mutate(id: UUID, field: String, user: LoggedInUser = admin) =
        query("""mutation { mutateContent(contentId: "$id") { $field } }""", user)

    private fun metadata(chapter: UUID = chapterId, tags: String = "[]") =
        """metadata: { name: "New", suggestedDate: "2030-01-01T00:00:00Z", rewardPoints: 7, chapterId: "$chapter", tagNames: $tags }"""

    private fun skillEvents(operation: CrudOperation) = published.of<SkillEntityChangedEvent>().filter { it.operation == operation }

    @Test
    fun `contents come in the order of the ids`() {
        val ids = List(4) { media("m$it") }.shuffled()
        assertThat(query("{ contentsByIds(ids: ${ids.gql()}) { id } }").uuids("contentsByIds[*].id")).isEqualTo(ids)
        query("{ contentsByIds(ids: ${(ids + UUID.randomUUID()).gql()}) { id } }").fails("MeitrexNotFoundException")
    }

    @Test
    fun `contents of other courses are out of reach`() {
        val mine = media()
        val foreign = media(chapter = otherChapterId)
        query("{ contentsByIds(ids: ${listOf(mine, foreign).gql()}) { id } }").fails("NoAccessToCourseException")
        query("""{ contentsByCourseIds(courseIds: ["$otherCourseId"]) { id } }""").fails("NoAccessToCourseException")
        query("""{ contentsByChapterIds(chapterIds: ["$otherChapterId"]) { id } }""").fails("NoAccessToCourseException")
        val found = query("{ findContentsByIds(ids: ${listOf(foreign, mine, UUID.randomUUID()).gql()}) { id } }")
        found.path("findContentsByIds[0]").valueIsNull()
        found.path("findContentsByIds[1].id").entity(UUID::class.java).isEqualTo(mine)
        found.path("findContentsByIds[2]").valueIsNull()
    }

    @Test
    fun `contents are listed by course and chapter`() {
        val first = media("a")
        val second = quiz("b", chapter = secondChapterId)
        val result = query(
            """{ contentsByCourseIds(courseIds: ["$courseId"]) { id }
                 contentsByChapterIds(chapterIds: ["$secondChapterId", "$chapterId"]) { id metadata { type } } }""",
        )
        assertThat(result.uuids("contentsByCourseIds[0][*].id")).containsExactlyInAnyOrder(first, second)
        assertThat(result.uuids("contentsByChapterIds[*][*].id")).containsExactly(second, first)
    }

    @Test
    fun `an assessment is created with items and skills`() {
        val id = quiz(skills = listOf("Loops", "Recursion"))
        assertThat(published.of<ContentChangeEvent>()).containsExactly(ContentChangeEvent(listOf(id), CrudOperation.CREATE))
        assertThat(skillEvents(CrudOperation.CREATE).map { it.skillName }).containsExactlyInAnyOrder("Loops", "Recursion")

        val result = query(
            """{ contentsByIds(ids: ["$id"]) { __typename metadata { name type courseId }
                 ... on Assessment { assessmentMetadata { skillPoints skillTypes initialLearningInterval required }
                                     items { id associatedBloomLevels associatedSkills { skillName skillCategory isCustomSkill } } } } }""",
        )
        result.path("contentsByIds[0].__typename").entity(String::class.java).isEqualTo("QuizAssessment")
        result.path("contentsByIds[0].assessmentMetadata.skillTypes").entityList(SkillType::class.java).containsExactly(SkillType.REMEMBER)
        result.path("contentsByIds[0].items[*].associatedSkills[*].skillName").entityList(String::class.java).containsExactly("Loops", "Recursion")
        result.path("contentsByIds[0].items[1].associatedBloomLevels").entityList(BloomLevel::class.java).containsExactly(BloomLevel.APPLY)
    }

    @Test
    fun `type and chapter have to fit`() {
        assertThatThrownBy { quiz(type = ContentType.MEDIA) }.isInstanceOf(InvalidInputException::class.java)
        assertThatThrownBy { media(tags = listOf("a", "a")) }.isInstanceOf(InvalidInputException::class.java)
        val id = quiz(type = ContentType.ASSIGNMENT)
        assertThat(assessment(id)).isInstanceOf(AssignmentAssessment::class.java)
        mutate(id, "updateMediaContent(input: { ${metadata()} }) { id }").fails("InvalidInputException")
        mutate(media(), "updateAssessment(input: { ${metadata()}, assessmentMetadata: { skillPoints: 1, skillTypes: [] } }) { id }")
            .fails("InvalidInputException")
        mutate(id, "updateAssessment(input: { ${metadata(otherChapterId)}, assessmentMetadata: { skillPoints: 1, skillTypes: [] } }) { id }")
            .fails("InvalidInputException")
    }

    @Test
    fun `only course administrators change contents`() {
        val id = media()
        for (role in listOf(UserRoleInCourse.STUDENT, UserRoleInCourse.TUTOR)) {
            mutate(id, "deleteContent", userInCourse(courseId, role)).fails("NoAccessToCourseException")
        }
        mutate(id, "deleteContent", userInCourse(otherCourseId, UserRoleInCourse.ADMINISTRATOR)).fails("NoAccessToCourseException")
        assertThat(contents.count()).isEqualTo(1)
    }

    @Test
    fun `media content is updated and moving it to another chapter takes it out of its stage`() {
        val id = media()
        stage(section(), required = listOf(id))
        published.all.clear()

        val updated = mutate(id, """updateMediaContent(input: { ${metadata(tags = """["x", "y"]""")} }) { required metadata { name tagNames rewardPoints } }""")
        updated.path("mutateContent.updateMediaContent.metadata.tagNames").entityList(String::class.java).containsExactly("x", "y")
        updated.path("mutateContent.updateMediaContent.required").entity(Boolean::class.javaObjectType).isEqualTo(true)
        assertThat(published.of<ContentChangeEvent>()).isEmpty()

        mutate(id, "updateMediaContent(input: { ${metadata(secondChapterId)} }) { required }")
            .path("mutateContent.updateMediaContent.required").entity(Boolean::class.javaObjectType).isEqualTo(false)
        assertThat(published.of<ContentChangeEvent>()).containsExactly(ContentChangeEvent(listOf(id), CrudOperation.UPDATE))
    }

    @Test
    fun `tags are added once and removed`() {
        val id = media(tags = listOf("a"))
        fun change(field: String) = mutate(id, "$field { metadata { tagNames } }").path("mutateContent.${field.substringBefore('(')}.metadata.tagNames")
            .entityList(String::class.java)
        change("""addTagToContent(tagName: "b")""").containsExactly("a", "b")
        change("""addTagToContent(tagName: "a")""").containsExactly("a", "b")
        change("""removeTagFromContent(tagName: "a")""").containsExactly("b")
        change("""removeTagFromContent(tagName: "never there")""").containsExactly("b")
        mutate(id, """addTagToContent(tagName: "") { id }""").fails("InvalidInputException")
    }

    @Test
    fun `updating an assessment keeps, changes, adds and removes items`() {
        val id = quiz(skills = listOf("Loops", "Recursion"))
        val kept = assessment(id).items.first()
        fun update(items: String) = mutate(
            id,
            "updateAssessment(input: { ${metadata()}, assessmentMetadata: { skillPoints: 9, skillTypes: [APPLY] } $items }) { id ... on Assessment { items { id } } }",
        )
        update("").path("mutateContent.updateAssessment.items").entityList(Any::class.java).hasSize(2)
        assertThat(assessment(id).assessmentMetadata.initialLearningInterval).isNull()

        val skill = kept.associatedSkills.single()
        update(
            """, items: [
              { associatedSkills: [{ skillName: "Trees", skillCategory: "Programming", isCustomSkill: true }], associatedBloomLevels: [CREATE] },
              { id: "${kept.id}", associatedSkills: [{ id: "${skill.id}", skillName: "Loops", skillCategory: "Programming", isCustomSkill: false }], associatedBloomLevels: [ANALYZE] }]""",
        ).path("mutateContent.updateAssessment.items[1].id").entity(UUID::class.java).isEqualTo(kept.id)
        val items = assessment(id).items
        assertThat(items.map { it.associatedSkills.single().skillName }).containsExactly("Trees", "Loops")
        assertThat(items[1].associatedSkills).containsExactly(skill)
        assertThat(items[1].associatedBloomLevels).containsExactly(BloomLevel.ANALYZE)

        val foreignItem = assessment(quiz(chapter = otherChapterId)).items.single().id
        update(""", items: [{ id: "$foreignItem", associatedSkills: [], associatedBloomLevels: [] }]""").fails("MeitrexNotFoundException")
    }

    @Test
    fun `items are added and updated through the contract`() {
        val id = quiz(skills = listOf("Loops"))
        val added = contentApi.addItem(id, item("loops"))
        assertThat(added.associatedSkills).isEqualTo(assessment(id).items.first().associatedSkills)

        val foreignSkill = assessment(quiz(chapter = otherChapterId, skills = listOf("Graphs"))).items.single().associatedSkills.single()
        val updated = contentApi.updateItem(
            id, ItemInput(added.id, listOf(SkillInput(foreignSkill.id, "Graphs", "Programming", false)), listOf(BloomLevel.CREATE)),
        )
        assertThat(updated.id).isEqualTo(added.id)
        assertThat(updated.associatedSkills.single().id).describedAs("skills are not shared between courses").isNotEqualTo(foreignSkill.id)
        assertThat(contentApi.itemsByIds(listOf(UUID.randomUUID(), added.id))).containsExactly(updated)
        assertThat(contentApi.skillsByCourseId(courseId).map { it.skillName }).containsExactly("Graphs", "Loops")
        assertThat(contentApi.skillsByChapterIds(listOf(chapterId, secondChapterId)).mapValues { it.value.size })
            .isEqualTo(mapOf(chapterId to 2, secondChapterId to 0))
        assertThatThrownBy { contentApi.updateItem(id, ItemInput(UUID.randomUUID(), emptyList(), emptyList())) }
            .isInstanceOf(MeitrexNotFoundException::class.java)
        assertThatThrownBy { contentApi.addItem(media(), item("x")) }.isInstanceOf(InvalidInputException::class.java)
    }

    @Test
    fun `deleting a content removes progress, stage link and the skills nobody else uses`() {
        val doomed = quiz(skills = listOf("Loops", "Recursion"))
        val remaining = quiz(skills = listOf("Loops"))
        stage(section(), required = listOf(doomed, remaining))
        succeed(doomed)
        published.all.clear()

        mutate(doomed, "deleteContent").path("mutateContent.deleteContent").entity(UUID::class.java).isEqualTo(doomed)
        assertThat(published.of<ContentChangeEvent>()).containsExactly(ContentChangeEvent(listOf(doomed), CrudOperation.DELETE))
        assertThat(skillEvents(CrudOperation.DELETE).map { it.skillName }).containsExactly("Recursion")
        assertThat(contentApi.sectionsByCourseId(courseId).single().stages.single().requiredContents.map { it.id }).containsExactly(remaining)
        mutate(doomed, "deleteContent").fails("MeitrexNotFoundException")
    }

    @Test
    fun `an assessment deleted through the contract no longer blocks its stage`() {
        val doomed = quiz()
        val next = media()
        val section = section()
        stage(section, required = listOf(doomed))
        stage(section, required = listOf(next))
        assertThat(contentApi.isAvailableToBeWorkedOn(next, student.id)).isFalse()
        published.all.clear()

        repeat(2) { contentApi.deleteContent(doomed) }
        assertThat(contentApi.isAvailableToBeWorkedOn(next, student.id)).isTrue()
        assertThat(contentApi.contentsByIds(listOf(doomed))).isEmpty()
        assertThat(published.of<ContentChangeEvent>()).containsExactly(ContentChangeEvent(listOf(doomed), CrudOperation.DELETE))
    }

    @Test
    fun `deleting a chapter deletes its contents and sections, once`() {
        val doomed = listOf(media(), quiz())
        stage(section(), required = doomed)
        val remaining = media(chapter = secondChapterId)
        section(secondChapterId)
        published.all.clear()

        repeat(2) { events.publish(ChapterChangeEvent(listOf(chapterId), CrudOperation.DELETE)) }
        awaitListeners()
        assertThat(contentApi.sectionsByCourseId(courseId).map { it.chapterId }).containsExactly(secondChapterId)
        assertThat(contents.findAll().map { it.id }).containsExactly(remaining)
        assertThat(published.of<ContentChangeEvent>().single().contentIds).containsExactlyInAnyOrderElementsOf(doomed)

        events.publish(CourseChangeEvent(courseId, CrudOperation.DELETE))
        awaitListeners()
        assertThat(contentApi.sectionsByCourseId(courseId)).isEmpty()
        assertThat(contents.count()).isZero()
    }

    @Test
    fun `changing a chapter leaves its sections alone`() {
        section()
        events.publish(ChapterChangeEvent(listOf(chapterId), CrudOperation.UPDATE))
        awaitListeners()
        assertThat(contentApi.sectionsByCourseId(courseId)).hasSize(1)
    }

    @Test
    fun `a deleted question takes its item and unused skills along`() {
        val id = quiz(skills = listOf("Loops", "Recursion"))
        val item = assessment(id).items.last().id
        repeat(2) { events.publish(ItemChangeEvent(item, CrudOperation.DELETE)) }
        awaitListeners()
        assertThat(skillEvents(CrudOperation.DELETE).map { it.skillName }).containsExactly("Recursion")
        assertThat(items.existsById(item)).isFalse()
        assertThat(assessment(id).items).hasSize(1)
    }

    @Test
    fun `a removed task takes its item along, however often and however late the event arrives`() {
        val id = quiz(type = ContentType.SUBMISSION, skills = listOf("Loops", "Recursion"))
        val (removed, remaining) = assessment(id).items.map { it.id }
        fun publishAndSettle() {
            repeat(2) { events.publish(ItemChangeEvent(removed, CrudOperation.DELETE)) }
            // a listener that fails leaves its publication behind
            awaitListeners()
        }
        publishAndSettle()
        assertThat(assessment(id).items.map { it.id }).containsExactly(remaining)
        contentApi.deleteContent(id)
        publishAndSettle()
    }

    @Test
    fun `assessments saved at once share a new skill`() {
        val start = CyclicBarrier(6)
        val ids = Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            List(6) { executor.submit<UUID> { start.await(); quiz("q$it", skills = listOf("Loops", "Recursion")) } }.map { it.get() }
        }
        assertThat(contentApi.skillsByCourseId(courseId).map { it.skillName }).containsExactly("Loops", "Recursion")
        assertThat(skillEvents(CrudOperation.CREATE)).hasSize(2)
        assertThat(ids.map { assessment(it).items.map { item -> item.associatedSkills.single().id } }.distinct()).hasSize(1)
    }

    /** An event publication is deleted when its listener has succeeded, so this waits for every delivery. */
    private fun awaitListeners() = await().atMost(Duration.ofSeconds(5)).untilAsserted {
        assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
    }
}
