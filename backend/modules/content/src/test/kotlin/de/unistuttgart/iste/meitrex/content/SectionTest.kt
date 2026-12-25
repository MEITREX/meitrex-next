package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.StageCompletedEvent
import de.unistuttgart.iste.meitrex.generated.dto.Stage
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.testing.userInCourse
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID
import java.util.concurrent.Executors

class SectionTest(@Autowired val jdbc: JdbcTemplate) : ContentModuleTest() {
    private fun mutate(section: UUID, field: String, user: LoggedInUser = admin) =
        query("""mutation { mutateSection(sectionId: "$section") { $field } }""", user)

    private fun sections() = contentApi.sectionsByCourseId(courseId)

    private fun stages(section: UUID): List<Stage> = sections().first { it.id == section }.stages

    @Test
    fun `sections are appended, renamed and deleted`() {
        val names = List(3) { "Section $it" }
        val ids = names.map { section(name = it) }
        assertThat(sections().map { it.name }).isEqualTo(names)
        mutate(ids[0], """updateSectionName(name: "Renamed") { name courseId chapterId }""")
            .path("mutateSection.updateSectionName.name").entity(String::class.java).isEqualTo("Renamed")

        val content = media()
        stage(ids[1], required = listOf(content))
        mutate(ids[1], "deleteSection").path("mutateSection.deleteSection").entity(UUID::class.java).isEqualTo(ids[1])
        assertThat(sections().map { it.name }).containsExactly("Renamed", "Section 2")
        assertThat(contentApi.contentsByChapterId(chapterId).single().required).isFalse()
        mutate(ids[1], "deleteSection").fails("MeitrexNotFoundException")
    }

    @Test
    fun `only course administrators change sections`() {
        val section = section()
        query("""mutation { createSection(input: { chapterId: "$chapterId", name: "x" }) { id } }""").fails("NoAccessToCourseException")
        query("""mutation { createSection(input: { chapterId: "$otherChapterId", name: "x" }) { id } }""", admin).fails("NoAccessToCourseException")
        mutate(section, "deleteSection", userInCourse(courseId, UserRoleInCourse.TUTOR)).fails("NoAccessToCourseException")
    }

    private fun update(section: UUID, stage: UUID, required: List<UUID>, optional: List<UUID> = emptyList(), user: LoggedInUser = admin) = mutate(
        section,
        """updateStage(input: { id: "$stage", requiredContents: ${required.gql()}, optionalContents: ${optional.gql()} }) { requiredContents { id required } }""",
        user,
    )

    private fun stageOf(id: UUID) = sections().flatMap { it.stages }.first { it.id == id }

    @Test
    fun `a stage has the given contents in the given order`() {
        val (first, second, third) = List(3) { media("m$it") }
        val section = section()
        val stage = stage(section, required = listOf(second, first), optional = listOf(third))
        assertThat(stageOf(stage).requiredContents.map { it.id }).containsExactly(second, first)
        assertThat(stageOf(stage).optionalContents.map { it.id }).containsExactly(third)

        update(section, stage, required = listOf(third), optional = listOf(second))
            .path("mutateSection.updateStage.requiredContents[0].required").entity(Boolean::class.javaObjectType).isEqualTo(true)
        assertThat(stageOf(stage).optionalContents.map { it.id }).containsExactly(second)
        assertThat(contentApi.contentsByIds(listOf(first)).single().required).isFalse()
    }

    @Test
    fun `contents move from other stages of the chapter, also of other sections`() {
        val (a, b, c, d, e) = List(5) { media("m$it") }
        val section = section()
        val source = stage(section, listOf(a, b, c))
        val sibling = stage(section, listOf(e))
        val otherSection = section()
        val target = stage(otherSection, listOf(d))
        succeed(b)

        update(otherSection, target, required = listOf(b, d), optional = listOf(e)).errors().verify()
        assertThat(stageOf(source).requiredContents.map { it.id }).containsExactly(a, c)
        assertThat(stageOf(sibling).requiredContents).isEmpty()
        assertThat(stageOf(target).requiredContents.map { it.id }).containsExactly(b, d)
        assertThat(stageOf(target).optionalContents.map { it.id }).containsExactly(e)
        assertThat(positions(source)).containsExactly(0, 1)
        assertThat(positions(target)).containsExactly(0, 1, 2)
        assertThat(progress.userProgress(student.id, listOf(b)).getValue(b).isLearned).isTrue()

        val created = stage(section, listOf(d)) // a new stage takes them as well
        assertThat(stageOf(created).requiredContents.map { it.id }).containsExactly(d)
        assertThat(positions(target)).containsExactly(0, 1)
    }

    private fun positions(stage: UUID) =
        jdbc.queryForList("select stage_position from content.content where stage_id = ? order by 1", Int::class.java, stage)

    @Test
    fun `contents from elsewhere are refused and nothing changes`() {
        val (first, second) = List(2) { media("m$it") }
        val section = section()
        val source = stage(section, listOf(first))
        val target = stage(section, listOf(second))
        val inOtherChapter = media("Other chapter", chapter = secondChapterId)
        val inOtherCourse = media("Secret", chapter = otherChapterId)
        listOf(inOtherChapter to "\"Other chapter\"", inOtherCourse to "$inOtherCourse", UUID.randomUUID().let { it to "$it" }).forEach { (stranger, shown) ->
            update(section, target, listOf(first, stranger)).errors().satisfy { errors ->
                assertThat(errors.single().extensions["exception"]).isEqualTo("InvalidInputException")
                assertThat(errors.single().message).contains(shown).doesNotContain("Secret")
            }
            mutate(section, "createStage(input: { requiredContents: [], optionalContents: ${listOf(stranger).gql()} }) { id }").fails("InvalidInputException")
        }
        update(section, target, listOf(first), user = userInCourse(courseId, UserRoleInCourse.TUTOR)).fails("NoAccessToCourseException")
        assertThat(stages(section).map { stage -> stage.id to stage.requiredContents.map { it.id } })
            .containsExactly(source to listOf(first), target to listOf(second))
    }

    @Test
    fun `moving contents completes no stage twice`() {
        val (a, b, c) = List(3) { media("m$it") }
        val section = section()
        val first = stage(section, listOf(a))
        val second = stage(section, listOf(b, c))
        succeed(a)
        update(section, second, listOf(a, b, c)).errors().verify()
        update(section, first, listOf(a, b)).errors().verify()
        assertThat(published.of<StageCompletedEvent>().map { it.stageId }).containsExactly(first)

        succeed(b) // completes the first stage again
        succeed(c)
        assertThat(published.of<StageCompletedEvent>().map { it.stageId }).containsExactly(first, second)
    }

    @Test
    fun `two stages that take the same contents at once do not both get them`() {
        val ids = List(4) { media("m$it") }
        val places = List(4) { section() }.map { it to stage(it) }
        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            places.map { (section, stage) -> executor.submit { update(section, stage, ids).errors().verify() } }.forEach { it.get() }
        }
        assertThat(places.map { (_, stage) -> stageOf(stage).requiredContents.map { it.id } }).containsOnlyOnce(ids).containsOnly(ids, emptyList())
    }

    @Test
    fun `sections are reordered by the complete list only`() {
        val (a, b, c) = List(3) { section(name = "Section $it") }
        val elsewhere = section(chapter = secondChapterId)
        fun reorder(ids: List<UUID>, user: LoggedInUser = admin, chapter: UUID = chapterId) =
            query("""mutation { updateSectionOrder(chapterId: "$chapter", sectionIds: ${ids.gql()}) { id sections { id } } }""", user)

        assertThat(reorder(listOf(c, a, b)).uuids("updateSectionOrder.sections[*].id")).containsExactly(c, a, b)
        listOf(listOf(a, b), listOf(a, b, b), listOf(a, b, elsewhere), listOf(a, b, c, elsewhere), listOf(a, b, c, c), emptyList())
            .forEach { reorder(it).fails("InvalidInputException") }
        listOf(student, tutor).forEach { reorder(listOf(a, b, c), it).fails("NoAccessToCourseException") }
        reorder(emptyList(), chapter = otherChapterId).fails("NoAccessToCourseException")
        assertThat(sections().filter { it.chapterId == chapterId }.map { it.id }).containsExactly(c, a, b)

        val last = section()
        assertThat(sections().filter { it.chapterId == chapterId }.map { it.id }).containsExactly(c, a, b, last)
    }

    @Test
    fun `stages are reordered and close ranks`() {
        val section = section()
        val (a, b, c) = List(3) { stage(section) }
        val reordered = mutate(section, "updateStageOrder(stages: ${listOf(c, a, b).gql()}) { stages { id position } }")
        assertThat(reordered.uuids("mutateSection.updateStageOrder.stages[*].id")).containsExactly(c, a, b)
        mutate(section, "updateStageOrder(stages: ${listOf(c, a).gql()}) { id }").fails("InvalidInputException")
        mutate(section, "updateStageOrder(stages: ${listOf(c, a, a).gql()}) { id }").fails("InvalidInputException")

        mutate(section, """deleteStage(id: "$c")""").path("mutateSection.deleteStage").entity(UUID::class.java).isEqualTo(c)
        assertThat(stages(section).map { it.id to it.position }).containsExactly(a to 0, b to 1)
    }

    @Test
    fun `stages created in one request do not collide`() {
        val section = section()
        val create = "createStage(input: { requiredContents: [], optionalContents: [] }) { id }"
        mutate(section, (1..5).joinToString(" ") { "s$it: $create" }).errors().verify()
        assertThat(stages(section).map { it.position }).containsExactly(0, 1, 2, 3, 4)
    }

    @Test
    fun `stages of other sections cannot be reached through one's own`() {
        val section = section()
        val other = section()
        val stage = stage(other)
        mutate(section, """deleteStage(id: "$stage")""").fails("MeitrexNotFoundException")
        mutate(section, """updateStage(input: { id: "$stage", requiredContents: [], optionalContents: [] }) { id }""").fails("MeitrexNotFoundException")
        assertThat(stages(other)).hasSize(1)
    }
}
