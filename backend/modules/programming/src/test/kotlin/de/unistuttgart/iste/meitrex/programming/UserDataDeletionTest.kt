package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.programming.build.LeaseLostException
import de.unistuttgart.iste.meitrex.programming.exercise.PushService
import de.unistuttgart.iste.meitrex.programming.git.GitDecision
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import de.unistuttgart.iste.meitrex.programming.git.RepositoryRemoval
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes

class UserDataDeletionTest(
    @Autowired private val domainEvents: DomainEvents,
    @Autowired private val removal: RepositoryRemoval,
    @Autowired private val pushes: PushService,
    @Autowired private val properties: ProgrammingProperties,
) : ProgrammingTest() {
    private val tables by lazy { jdbc.sql("select tablename from pg_tables where schemaname = 'programming'").query(String::class.java).list().filterNotNull() }

    private fun rows(vararg ids: UUID): List<String> = tables.flatMap { table ->
        jdbc.sql("select t::text from programming.$table t").query(String::class.java).list().filterNotNull()
            .filter { row -> ids.any { it.toString() in row } }.map { "$table: $it" }
    }.sorted()

    private fun directory(repository: UUID): Path = storage.open(repository).use { it.directory.toPath() }

    /** Another test leaves a huge file without content. */
    private fun filesWith(text: String) = Files.walk(properties.repositoriesPath).use { files ->
        files.filter { text in it.toString() || it.isRegularFile() && it.fileSize() < 10_000_000 && text in it.readBytes().toString(Charsets.ISO_8859_1) }.toList()
    }

    private fun delete(user: LoggedInUser, courseId: UUID? = null) {
        domainEvents.publish(UserDataDeletionEvent(user.id, courseId))
        await().until { jdbc.sql("select count(*) from platform.event_publication").query(Int::class.java).single() == 0 }
        removal.run()
    }

    private fun leave(user: LoggedInUser) = every { courses.membershipsOfUser(user.id, any()) } returns emptyList()

    /** Starts [exercise] and pushes; the build passes. */
    private fun work(exercise: UUID, user: LoggedInUser): Started = start(exercise, user).also {
        val git = Git.clone(url(it.repository, token(it.repository, user)))
        git.commit("src/a" to "by ${user.id}")
        check(git.push().exitCode == 0)
        finishBuild(passed = listOf("a"), failed = listOf("b"))
    }

    @Test
    fun `the data of one course and then of all go, and nobody else's`() {
        val exercise = readyExercise("a", "b")
        val elsewhere = readyExercise("a", "b")
        val mine = work(exercise, student)
        val others = work(exercise, otherStudent)
        val mineElsewhere = work(elsewhere, student)
        // both in one course so far, because that is what the test can start exercises in
        val otherCourse = UUID.randomUUID()
        jdbc.sql("update programming.exercise set course_id = :course where assessment_id = :id").param("course", otherCourse).param("id", elsewhere).update()
        val directories = listOf(mine, others, mineElsewhere).map { directory(it.repository) }
        val ofOthers = rows(otherStudent.id, others.participation, others.repository)
        val ofElsewhere = rows(mineElsewhere.participation, mineElsewhere.repository)
        assertThat(ofOthers).hasSizeGreaterThanOrEqualTo(4)

        val before = rows(student.id)
        delete(student, course)
        assertThat(rows(student.id)).describedAs("a member again").isEqualTo(before)

        leave(student)
        repeat(2) { delete(student, course) }
        assertThat(rows(mine.participation, mine.repository)).isEmpty()
        assertThat(rows(mineElsewhere.participation, mineElsewhere.repository)).isEqualTo(ofElsewhere)
        assertThat(directories.map { it.toFile().exists() }).containsExactly(false, true, true)

        repeat(2) { delete(student) }
        assertThat(rows(student.id, mineElsewhere.participation, mineElsewhere.repository)).isEmpty()
        assertThat(filesWith(student.id.toString())).isEmpty()
        assertThat(directories.map { it.toFile().exists() }).containsExactly(false, true, false)
        assertThat(rows(otherStudent.id, others.participation, others.repository)).isEqualTo(ofOthers)
        for (table in listOf("submission", "build_job", "result")) {
            assertThat(jdbc.sql("select count(*) from programming.$table").query(Int::class.java).single()).describedAs("$table of staff and the other student").isEqualTo(5)
        }
    }

    @Test
    fun `builds that staff have started stay without their name`() {
        val exercise = readyExercise("a", "b")
        val repository = start(exercise).repository
        api.asUser(tutor).document("""mutation { requestProgrammingBuild(repositoryId: "$repository") { id } }""").executeAndVerify()
        finishBuild(passed = listOf("a", "b"))
        val solution = repository(exercise, ProgrammingRepositoryKind.SOLUTION)
        val git = Git.clone(url(solution, token(solution, admin)))
        git.commit("src/a" to "1")
        assertThat(git.push().exitCode).isZero()
        val submissions = jdbc.sql("select count(*) from programming.submission").query(Int::class.java).single()

        for (staff in listOf(admin, tutor)) {
            leave(staff)
            delete(staff)
            assertThat(rows(staff.id)).isEmpty()
            assertThat(filesWith(staff.id.toString())).isEmpty()
        }
        assertThat(jdbc.sql("select count(*) from programming.submission where pushed_by = :nobody").param("nobody", DELETED_USER).query(Int::class.java).single())
            .isEqualTo(submissions)
        assertThat(storage.head(solution)).isEqualTo(git.ok("rev-parse", "HEAD"))
    }

    @Test
    fun `waiting and running builds end, and late results and pushes bring nothing back`() {
        val exercise = readyExercise("a", "b")
        val (participation, repository) = start(exercise)
        val (_, waiting) = start(exercise, otherStudent)
        val token = token(repository)
        val clone = Git.clone(url(repository, token))
        clone.commit("src/a" to "1")
        clone.push()
        val job = queue.claim("test")!!
        clone.commit("src/a" to "2")
        clone.push()
        val push = GitDecision.Allowed(repositories.findById(repository).get(), exercises.findById(exercise).get(), student.id)
        gradings.clear()
        delete(student)

        assertThat(queue.claim("test")).isNull()
        assertThat(queue.heartbeat(job.jobId, job.leaseToken, "test").cancel).isTrue()
        val result = BuildProtocol.Result(BuildProtocol.Outcome.SUCCEEDED, emptyList(), listOf(BuildProtocol.Test("a", BuildProtocol.TestOutcome.PASSED, null, 1)), false)
        assertThatThrownBy { queue.finish(job.jobId, job.leaseToken, result) }.isInstanceOf(LeaseLostException::class.java)
        assertThatThrownBy { queue.writeInput(job.jobId, job.leaseToken, OutputStream.nullOutputStream()) }
            .isInstanceOf(LeaseLostException::class.java)
        clone.commit("src/a" to "3")
        assertThat(clone.push().exitCode).isNotZero()
        assertThat(pushes.refusal(push)).isEqualTo("The repository was deleted.")
        assertThat(pushes.accepted(push, clone.ok("rev-parse", "HEAD"))).isEqualTo("The repository was deleted.\n")
        pushes.recordMissed()

        assertThat(rows(student.id, participation, repository)).isEmpty()
        assertThat(gradings).isEmpty()
        assertThat(directory(waiting)).exists()
    }

    @Test
    fun `files that could not be deleted at once are deleted later`() {
        val exercise = readyExercise("a", "b")
        val repository = start(exercise).repository
        val directory = directory(repository)
        assertThat(storage.exclusively(setOf(repository)) { delete(student) }).describedAs("during a push").isTrue()
        assertThat(rows(student.id)).isEmpty()
        assertThat(directory).exists()

        // the volume is not there
        RepositoryRemoval(jdbc, GitStorage(ProgrammingProperties(repositoriesPath = Path.of("/does/not/exist")))).run()
        assertThat(rows(repository)).hasSize(1)
        removal.run()
        assertThat(directory).doesNotExist()
        assertThat(rows(repository)).isEmpty()
    }

    @Test
    fun `new repositories are deleted only if they never get a row`() {
        val exercise = readyExercise("a", "b")
        val used = start(exercise).repository
        val unused = UUID.randomUUID()
        removal.expect(listOf(unused))
        storage.create(unused, emptyMap(), "Start")
        val directories = listOf(used, unused).map(::directory)
        removal.run()
        assertThat(directories).describedAs("maybe still being created").allSatisfy { assertThat(it).exists() }

        jdbc.sql("update programming.repository_removal set due_at = now() - interval '1 minute'").update()
        removal.run()
        assertThat(directories.map { it.toFile().exists() }).containsExactly(true, false)
        assertThat(jdbc.sql("select count(*) from programming.repository_removal").query(Int::class.java).single()).isZero()
    }
}
