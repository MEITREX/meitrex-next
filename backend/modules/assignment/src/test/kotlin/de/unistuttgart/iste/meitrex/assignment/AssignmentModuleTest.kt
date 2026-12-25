package de.unistuttgart.iste.meitrex.assignment

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.assignment.core.AssignmentEntity
import de.unistuttgart.iste.meitrex.assignment.core.AssignmentExerciseEntity
import de.unistuttgart.iste.meitrex.assignment.core.AssignmentRepository
import de.unistuttgart.iste.meitrex.assignment.core.AssignmentSubexerciseEntity
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentType
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.UmlAssessment
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.util.UUID

/** The AI module declares this setting; here it is a mock. */
val COURSE_AI = BooleanSetting("ai.enabled", "AI features", "", default = true, overridableInCourse = true, globalOffWins = true)

@TestConfiguration
class SettingsOfOtherModules {
    @Bean
    fun aiModuleSettings() = SettingsContribution(COURSE_AI)
}

@Import(SettingsOfOtherModules::class)
@ModuleTest
abstract class AssignmentModuleTest {
    @MockkBean lateinit var contents: ContentApi
    @MockkBean lateinit var courses: CourseApi
    @MockkBean lateinit var ai: AiApi

    /** For the signed-in user, not for this module. */
    @MockkBean lateinit var users: UserApi

    @Autowired lateinit var api: GraphQlApi
    @Autowired lateinit var published: PublishedEvents
    @Autowired lateinit var assignments: AssignmentRepository
    @Autowired lateinit var settings: SettingsService

    val courseId: UUID = UUID.randomUUID()
    val assessmentId: UUID = UUID.randomUUID()
    val chapterId: UUID = UUID.randomUUID()
    val admin = userInCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
    val tutor = userInCourse(courseId, UserRoleInCourse.TUTOR)
    val student = userInCourse(courseId)
    val stranger = userInCourse(UUID.randomUUID(), UserRoleInCourse.ADMINISTRATOR)

    @BeforeEach
    fun defaults() {
        every { courses.courseIdOfChapter(chapterId) } returns courseId
        every { ai.enabled } returns true
        every { contents.isAvailableToBeWorkedOn(any(), any()) } returns true
        every { contents.contentIdsAvailableTo(any(), any()) } returns listOf(assessmentId)
        items()
        every { contents.addItem(assessmentId, any()) } answers { Item(UUID.randomUUID(), emptyList(), emptyList()).also { added += it.id to secondArg() } }
        every { contents.updateItem(assessmentId, any()) } answers { Item(secondArg<ItemInput>().id!!, emptyList(), emptyList()) }
    }

    @AfterEach
    fun resetSettings() {
        settings.all.forEach { settings.reset(it.key, null) }
    }

    fun run(user: LoggedInUser, document: String): GraphQlTester.Response = api.asUser(user).document(document).execute()

    fun GraphQlTester.Response.failsWith(exception: String, message: String = "", code: String? = null) = errors().satisfy {
        assertThat(it).isNotEmpty
        assertThat(it.first().extensions["exception"]).isEqualTo(exception)
        assertThat(it.first().message).contains(message)
        if (code != null) assertThat(it.first().extensions["code"]).isEqualTo(code)
    }

    fun GraphQlTester.Response.text(path: String): String? = path(path).entity(Any::class.java).get().toString()

    /** Exercise 1 with 3 + 2 credits, exercise 2 with 5 credits and no parts. */
    fun sheet(itemIds: List<UUID> = List(4) { UUID.randomUUID() }): AssignmentEntity {
        val sheet = AssignmentEntity(assessmentId, courseId, AssignmentType.EXERCISE_SHEET, totalCredits = 10.0)
        sheet.exercises += AssignmentExerciseEntity(itemIds[0], 5.0, "1").also {
            it.subexercises += AssignmentSubexerciseEntity(itemIds[1], 3.0, "a")
            it.subexercises += AssignmentSubexerciseEntity(itemIds[2], 2.0, "b")
        }
        sheet.exercises += AssignmentExerciseEntity(itemIds[3], 5.0, "2")
        return assignments.save(sheet)
    }

    fun members(vararg ids: UUID) {
        every { courses.membershipsInCourse(courseId) } returns ids.map { CourseMembership(it, courseId, UserRoleInCourse.STUDENT, mockk()) }
    }

    /** Items created in the content module, in order. */
    val added = mutableListOf<Pair<UUID, CreateItemInput>>()

    private fun assessment(items: List<Item>) = AssignmentAssessment(mockk(), assessmentId, mockk { every { name } returns "Library" }, mockk(), mockk(), items, true, false)

    /** The items the assessment has. */
    fun items(vararg ids: UUID) {
        every { contents.contentsByIds(listOf(assessmentId)) } returns listOf(assessment(ids.map { Item(it, emptyList(), emptyList()) }))
    }

    fun createdAssignment() {
        every { contents.createAssessment(courseId, any()) } returns assessment(emptyList())
    }

    fun createdUmlAssessment() {
        every { contents.createAssessment(courseId, any()) } returns mockk<UmlAssessment>(relaxed = true) { every { id } returns assessmentId }
    }

    fun assessmentInput(type: String, name: String = "Sheet 1") = """assessmentInput: {
        metadata: {name: "$name", type: $type, suggestedDate: "2026-10-01T00:00:00Z", rewardPoints: 1, chapterId: "$chapterId", tagNames: []},
        assessmentMetadata: {skillPoints: 1, skillTypes: [APPLY]}
    }"""

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("meitrex.assignment.uml.poll-interval") { "1h" }
        }
    }
}
