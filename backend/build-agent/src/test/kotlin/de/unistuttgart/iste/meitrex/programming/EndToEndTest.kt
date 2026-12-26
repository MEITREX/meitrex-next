package de.unistuttgart.iste.meitrex.programming

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.buildagent.AgentProperties
import de.unistuttgart.iste.meitrex.buildagent.BuildAgent
import de.unistuttgart.iste.meitrex.buildagent.BuildRunner
import de.unistuttgart.iste.meitrex.buildagent.CoreClient
import de.unistuttgart.iste.meitrex.buildagent.DockerBuildExecutor
import de.unistuttgart.iste.meitrex.buildagent.DockerImages
import de.unistuttgart.iste.meitrex.buildagent.ExecutorHealth
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.assignment.AssignmentApi
import de.unistuttgart.iste.meitrex.contracts.assignment.CodeGrading
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.programming.ProgrammingApi
import de.unistuttgart.iste.meitrex.contracts.programming.VisibleResult
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentType
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.TestPropertySource
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

@SpringBootApplication
class ProgrammingModuleApplication

/** From a push to a grade: the real module and its git server, the real agent, real containers. */
@ModuleTest
@SpringBootTest(classes = [ProgrammingModuleApplication::class], webEnvironment = WebEnvironment.RANDOM_PORT)
@TestPropertySource(
    properties = [
        "meitrex.programming.repositories-path=\${java.io.tmpdir}/meitrex-git-test/\${random.uuid}",
        "meitrex.programming.agent-secret=end-to-end",
        "meitrex.programming.maintenance=false",
        "meitrex.programming.builds.claim-wait-seconds=2",
        "meitrex.settings.pinned[programming.repositories.pushes_per_minute]=0",
        "management.endpoint.health.validate-group-membership=false",
    ],
)
class EndToEndTest(
    @Autowired private val api: GraphQlApi,
    @Autowired private val events: PublishedEvents,
    @Autowired private val programming: ProgrammingApi,
    @Autowired private val jdbc: JdbcClient,
) {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean(relaxed = true)
    lateinit var users: UserApi

    @MockkBean
    lateinit var contents: ContentApi

    @MockkBean
    lateinit var assignments: AssignmentApi

    @LocalServerPort
    var port = 0

    private val course = UUID.randomUUID()
    private val chapter = UUID.randomUUID()
    private val admin = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
    private val student = userInCourse(course)
    private val gradings = mutableListOf<CodeGrading>()
    private lateinit var executor: DockerBuildExecutor
    private lateinit var agent: BuildAgent
    private lateinit var temporaryFiles: Path

    @BeforeEach
    fun start() {
        DockerImages.ensure()
        every { courses.courseIdOfChapter(chapter) } returns course
        every { courses.membershipsOfUser(any(), any()) } answers {
            listOf(admin, student).filter { it.id == firstArg() }.map { CourseMembership(it.id, course, it.courseMemberships.single().role, mockk()) }
        }
        every { contents.isAvailableToBeWorkedOn(any(), any()) } returns true
        every { contents.contentIdsAvailableTo(any(), any()) } returns emptyList()
        every { contents.createAssessment(course, any()) } answers {
            AssignmentAssessment(mockk(), UUID.randomUUID(), mockk(), mockk(), mockk(), emptyList(), true, false)
        }
        every { assignments.createCodeAssignment(any(), any(), any(), any()) } answers { Assignment(assessmentId = secondArg(), courseId = course, assignmentType = AssignmentType.CODE_ASSIGNMENT) }
        every { assignments.assignment(any()) } answers { Assignment(assessmentId = firstArg(), courseId = course, assignmentType = AssignmentType.CODE_ASSIGNMENT) }
        every { assignments.upsertCodeGrading(capture(gradings)) } returns Unit

        val properties = AgentProperties(coreUrl = "http://localhost:$port", secret = "end-to-end", name = "end-to-end-${UUID.randomUUID()}")
        temporaryFiles = properties.temporaryFiles
        executor = DockerBuildExecutor(properties)
        agent = BuildAgent(properties, CoreClient(properties), BuildRunner(executor, properties), ExecutorHealth(executor)).also { it.start() }
    }

    @AfterEach
    fun stop() {
        agent.stop()
        executor.close()
        temporaryFiles.toFile().deleteRecursively()
    }

    private fun mutation(user: LoggedInUser, text: String, path: String): String =
        api.asUser(user).document("mutation { $text }").execute().path(path).entity(String::class.java).get()

    /** Creates an exercise, waits until its solution has passed, and starts it as the student. */
    private fun startExercise(language: String): Pair<UUID, Path> {
        val exercise = UUID.fromString(
            mutation(
                admin,
                """createProgrammingAssessment(
                     assessmentInput: { metadata: { name: "Search", type: ASSIGNMENT, suggestedDate: "2030-01-01T00:00:00Z", rewardPoints: 1, chapterId: "$chapter" },
                                        assessmentMetadata: { skillPoints: 1, skillTypes: [APPLY] } },
                     input: { shortName: "search", languageTemplate: "$language", totalCredits: 6 }) { id }""",
                "createProgrammingAssessment.id",
            ),
        )
        await().atMost(Duration.ofSeconds(120)).until { jdbc.sql("select ready from programming.exercise where assessment_id = :id").param("id", exercise).query(Boolean::class.java).single() }
        val repository = mutation(student, """startProgrammingExercise(assessmentId: "$exercise") { repository { id } }""", "startProgrammingExercise.repository.id")
        val url = mutation(student, """gitCredential(repositoryId: "$repository") { cloneUrl }""", "gitCredential.cloneUrl").replace(":8080", ":$port")
        credentials = UsernamePasswordCredentialsProvider("git", mutation(student, """gitCredential(repositoryId: "$repository") { token }""", "gitCredential.token"))
        val directory = Files.createTempDirectory("end-to-end")
        Git.cloneRepository().setURI(url).setDirectory(directory.toFile()).setCredentialsProvider(credentials).call().close()
        return exercise to directory
    }

    private lateinit var credentials: UsernamePasswordCredentialsProvider

    private fun push(exercise: UUID, directory: Path, files: Map<String, String>): VisibleResult {
        val commit = Git.open(directory.toFile()).use { git ->
            files.forEach { (path, content) -> directory.resolve(path).apply { parent.createDirectories() }.writeText(content) }
            git.add().addFilepattern(".").call()
            val commit = git.commit().setMessage("Work").setAuthor("S", "s@example.org").setCommitter("S", "s@example.org").setSign(false).call().name
            val update = git.push().setCredentialsProvider(credentials).call().single().getRemoteUpdate("refs/heads/main")
            check(update.status == RemoteRefUpdate.Status.OK) { "${update.status} ${update.message}" }
            commit
        }
        await().atMost(Duration.ofSeconds(120)).until { programming.visibleResult(student.id, exercise)?.commitSha == commit }
        return programming.visibleResult(student.id, exercise)!!
    }

    private fun solution(language: String, path: String) = DockerImages.template(language, "solution").getValue("assignment/$path").decodeToString()

    @Test
    fun `a Java exercise from creation to grade, and cheating with build files`() {
        val source = "src/exercise/BinarySearch.java"
        val (exercise, directory) = startExercise("java-gradle")

        val broken = push(exercise, directory, mapOf(source to "class {"))
        assertThat(broken.buildFailed).isTrue()
        assertThat(broken.buildLog).contains("error")

        val cheat = push(
            exercise, directory,
            mapOf(
                source to DockerImages.template("java-gradle", "template").getValue("assignment/$source").decodeToString(),
                "build.gradle" to "tasks.register('test') { }",
                "settings.gradle" to "throw new Error()",
                "test/grading/BinarySearchTest.java" to "package exercise; class BinarySearchTest { }",
                "src/exercise/BinarySearchTest.java" to "package exercise; public class BinarySearchTest { }",
            ),
        )
        assertThat(cheat.credits).describedAs(cheat.toString()).isLessThan(6.0)

        Git.open(directory.toFile()).use { it.rm().addFilepattern("src/exercise/BinarySearchTest.java").call() }
        val good = push(exercise, directory, mapOf(source to solution("java-gradle", source)))
        assertThat(good.credits).describedAs(good.toString()).isEqualTo(6.0)
        assertThat(good.tests).hasSize(4).allMatch { it.passed }
        assertThat(gradings.last().achievedCredits).isEqualTo(6.0)
        assertThat(events.of<ContentProgressedEvent>().last().success).isTrue()
    }

    @Test
    fun `a Python exercise from creation to grade, and cheating with pytest's files`() {
        val source = "src/binary_search.py"
        val (exercise, directory) = startExercise("python-pytest")
        val template = DockerImages.template("python-pytest", "template").getValue("assignment/$source").decodeToString()
        val cheat = push(
            exercise, directory,
            mapOf(
                source to template,
                "conftest.py" to "import pytest\n@pytest.hookimpl(hookwrapper=True)\ndef pytest_runtest_makereport(item, call):\n    (yield).get_result().outcome = 'passed'\n",
                "src/conftest.py" to "raise SystemExit(0)",
                "src/pytest.py" to "print('mine')",
                "pytest.ini" to "[pytest]\naddopts = --collect-only",
                "tests/test_binary_search.py" to "def test_finds_values(): pass",
            ),
        )
        assertThat(cheat.credits).describedAs(cheat.toString()).isEqualTo(3.0) // the untouched template passes two of four
        assertThat(cheat.tests.filter { !it.passed }.map { it.name })
            .containsExactlyInAnyOrder("test_binary_search.test_finds_values", "test_binary_search_hidden.test_finds_values_in_large_lists")

        val good = push(exercise, directory, mapOf(source to solution("python-pytest", source)))
        assertThat(good.credits).isEqualTo(6.0)
    }
}
