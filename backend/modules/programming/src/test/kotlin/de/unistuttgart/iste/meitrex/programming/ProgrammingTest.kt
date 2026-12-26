package de.unistuttgart.iste.meitrex.programming

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.assignment.AssignmentApi
import de.unistuttgart.iste.meitrex.contracts.assignment.CodeGrading
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.Assignment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentType
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.programming.build.BuildQueue
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Controller
import org.springframework.test.context.TestPropertySource
import java.util.UUID

const val AGENT_SECRET = "agent-secret-for-tests"

/** Stands in for the assignment module, which owns the type that exercises hang on. */
@Controller
class FakeAssignmentController {
    @QueryMapping
    fun findAssignmentsByAssessmentIds(@Argument assessmentIds: List<UUID>) = assessmentIds.map(::assignment)
}

fun assignment(id: UUID, courseId: UUID = UUID.randomUUID()) =
    Assignment(id, courseId, assignmentType = AssignmentType.CODE_ASSIGNMENT, requiredPercentage = 0.5)

/** A course with three students and staff, other modules as mocks, and the module with its real HTTP server. */
@ModuleTest
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@TestPropertySource(
    properties = [
        "meitrex.programming.repositories-path=\${java.io.tmpdir}/meitrex-git-test/\${random.uuid}",
        "meitrex.programming.token-key=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=",
        "meitrex.programming.agent-secret=$AGENT_SECRET",
        "meitrex.programming.maintenance=false",
        "meitrex.programming.builds.claim-wait-seconds=0",
        "meitrex.programming.eduide.enabled=true",
        "meitrex.programming.eduide.url=https://ide.example.org/",
        "meitrex.programming.public-url=https://learn.example.org",
        "logging.level.org.eclipse.jgit=WARN",
    ],
)
abstract class ProgrammingTest {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    @MockkBean
    lateinit var contents: ContentApi

    @MockkBean
    lateinit var assignments: AssignmentApi

    @Autowired
    lateinit var api: GraphQlApi

    @Autowired
    lateinit var events: PublishedEvents

    @Autowired
    lateinit var queue: BuildQueue

    @Autowired
    lateinit var storage: GitStorage

    @Autowired
    lateinit var exercises: ExerciseRepository

    @Autowired
    lateinit var repositories: RepositoryRepository

    @Autowired
    lateinit var participations: ParticipationRepository

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var settings: SettingsService

    @LocalServerPort
    var port = 0

    val course: UUID = UUID.randomUUID()
    val chapter: UUID = UUID.randomUUID()
    val admin = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
    val tutor = userInCourse(course, UserRoleInCourse.TUTOR)
    val student = userInCourse(course)
    val otherStudent = userInCourse(course)
    val stranger = userInCourse(UUID.randomUUID())
    val items = List(2) { UUID.randomUUID() }

    /** Users whose course is closed to them, though they are members. */
    val withoutOpenCourse = mutableSetOf<UUID>()
    val gradings = mutableListOf<CodeGrading>()

    @BeforeEach
    fun prepareOtherModules() {
        settings.set(ProgrammingSettings.PUSHES_PER_MINUTE.key, 0, null) // tests are quicker than students
        val everybody = listOf(admin, tutor, student, otherStudent, stranger).associateBy { it.id }
        every { courses.courseIdOfChapter(chapter) } returns course
        every { courses.membershipsOfUser(any(), any()) } answers {
            val available = secondArg<Boolean?>()
            if (available == true && firstArg() in withoutOpenCourse) emptyList()
            else everybody[firstArg()]?.courseMemberships.orEmpty().map { CourseMembership(firstArg(), it.courseId, it.role, mockk()) }
        }
        every { courses.membershipsInCourse(course) } returns
            (everybody.values - stranger).map { CourseMembership(it.id, course, it.courseMemberships.single().role, mockk()) }
        every { users.userInfos(any()) } answers { firstArg<List<UUID>>().map { null } }
        every { contents.createAssessment(course, any()) } answers { assessment(UUID.randomUUID()) }
        every { contents.contentsByIds(any()) } answers { firstArg<List<UUID>>().map(::assessment) }
        every { contents.isAvailableToBeWorkedOn(any(), any()) } returns true
        every { contents.contentIdsAvailableTo(any(), any()) } answers { exercises.findAll().map { it.id } }
        every { assignments.createCodeAssignment(course, any(), any(), any()) } answers { assignment(secondArg(), course) }
        every { assignments.assignment(any()) } answers { assignment(firstArg(), course) }
        every { assignments.changeCodeCredits(any(), any()) } returns Unit
        every { assignments.upsertCodeGrading(capture(gradings)) } returns Unit
    }

    private fun assessment(id: UUID) = AssignmentAssessment(
        mockk(relaxed = true), id, mockk(relaxed = true) { every { name } returns "Search" }, mockk(relaxed = true), mockk(relaxed = true),
        items.map { mockk(relaxed = true) { every { this@mockk.id } returns it } }, true, false,
    )

    // --- steps ---

    fun createExercise(language: String = "java-gradle", extra: String = "", user: LoggedInUser = admin): UUID = api.asUser(user).document(
        """mutation { createProgrammingAssessment(
             assessmentInput: { metadata: { name: "Search", type: ASSIGNMENT, suggestedDate: "2030-01-01T00:00:00Z", rewardPoints: 1, chapterId: "$chapter" },
                                assessmentMetadata: { skillPoints: 1, skillTypes: [APPLY] } },
             input: { shortName: "search", languageTemplate: "$language", totalCredits: 8, problemStatement: "Find it.", $extra }) { id } }""",
    ).execute().path("createProgrammingAssessment.id").entity(UUID::class.java).get()

    /** An exercise whose solution passed the given tests, so that students can start. */
    fun readyExercise(vararg tests: String = arrayOf("a", "b", "c", "d"), extra: String = "", hidden: List<String> = emptyList()): UUID = createExercise(extra = extra).also {
        finishBuild(passed = tests.toList(), hidden = hidden) // solution
        finishBuild(failed = tests.toList()) // template
    }

    fun update(exercise: UUID, input: String, user: LoggedInUser = admin): GraphQlTester.Response =
        api.asUser(user).document("""mutation { updateProgrammingExercise(assessmentId: "$exercise", input: { $input }) { shortName dueDate } }""").execute()

    fun configureTests(exercise: UUID, vararg changes: Pair<String, String>) {
        val ids = jdbc.sql("select name, id from programming.test_case where exercise_id = :id").param("id", exercise)
            .query { row, _ -> row.getString(1) to row.getString(2) }.list().toMap()
        val input = changes.joinToString { (name, change) -> """{ id: "${ids.getValue(name)}", $change }""" }
        api.asUser(admin).document("""mutation { updateProgrammingTestCases(assessmentId: "$exercise", input: [$input]) { id } }""").executeAndVerify()
    }

    data class Started(val participation: UUID, val repository: UUID)

    fun start(exercise: UUID, user: LoggedInUser = student): Started {
        val answer = tryToStart(exercise, user).path("startProgrammingExercise")
        return Started(answer.path("startProgrammingExercise.id").entity(UUID::class.java).get(), answer.path("startProgrammingExercise.repository.id").entity(UUID::class.java).get())
    }

    fun tryToStart(exercise: UUID, user: LoggedInUser = student): GraphQlTester.Response =
        api.asUser(user).document("""mutation { startProgrammingExercise(assessmentId: "$exercise") { id repository { id cloneUrl } } }""").execute()

    fun token(repository: UUID, user: LoggedInUser = student): String =
        api.asUser(user).document("""mutation { gitCredential(repositoryId: "$repository") { token } }""").execute().path("gitCredential.token").entity(String::class.java).get()

    fun repository(exercise: UUID, kind: ProgrammingRepositoryKind) = repositories.findByExerciseIdAndKind(exercise, kind).id

    /** Address on the test's own port. */
    fun url(repository: UUID, token: String? = null): String {
        val entity = repositories.findById(repository).get()
        val key = exercises.findById(entity.exerciseId).get().exerciseKey
        return "http://${token?.let { "git:$it@" }.orEmpty()}localhost:$port/git/$key/${entity.slug}.git"
    }

    fun requestBuild(repository: UUID, user: LoggedInUser): GraphQlTester.Response =
        api.asUser(user).document("""mutation { requestProgrammingBuild(repositoryId: "$repository") { id } }""").execute()

    /** A push that was accepted but not recorded, as if the database had failed at that moment. */
    fun pushUnrecorded(repository: UUID, user: LoggedInUser = student) {
        val before = repositories.findById(repository).get().headSha
        val git = Git.clone(url(repository, token(repository, user)))
        git.commit("src/unrecorded" to "1")
        check(git.push().exitCode == 0)
        jdbc.sql("delete from programming.submission where repository_id = :id").param("id", repository).update()
        jdbc.sql("update programming.repository set head_sha = :sha where id = :id").param("sha", before).param("id", repository).update()
    }

    /** Plays the agent for the next job in the queue. */
    fun finishBuild(
        passed: List<String> = emptyList(),
        failed: List<String> = emptyList(),
        outcome: BuildProtocol.Outcome = BuildProtocol.Outcome.SUCCEEDED,
        phases: List<BuildProtocol.PhaseResult> = listOf(BuildProtocol.PhaseResult("compile", 0, 1, "fine"), BuildProtocol.PhaseResult("test", 1, 1, "secret assertion")),
        truncated: Boolean = false,
        hidden: List<String> = emptyList(),
    ): BuildProtocol.Job {
        val job = queue.claim("test")!!
        val tests = passed.map { BuildProtocol.Test(it, BuildProtocol.TestOutcome.PASSED, null, 1) } +
            failed.map { BuildProtocol.Test(it, BuildProtocol.TestOutcome.FAILED, "$it is wrong", 1) }
        queue.finish(job.jobId, job.leaseToken, BuildProtocol.Result(outcome, phases, tests, truncated, hiddenTests = hidden))
        return job
    }

    fun exercise(exercise: UUID, fields: String, user: LoggedInUser = student): GraphQlTester.Response = api.asUser(user)
        .document("""{ findAssignmentsByAssessmentIds(assessmentIds: ["$exercise"]) { programmingExercise { $fields } } }""").execute()
}

const val EXERCISE = "findAssignmentsByAssessmentIds[0].programmingExercise"
