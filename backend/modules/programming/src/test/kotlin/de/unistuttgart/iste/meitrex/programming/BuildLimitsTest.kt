package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.programming.git.GitTokens
import de.unistuttgart.iste.meitrex.programming.grading.BuildLogs
import de.unistuttgart.iste.meitrex.programming.persistence.GitTokenRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TokenPurpose
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

/** The limits of PRG-04 and PRG-05: a build request makes no hand-in of its own, rebuilds do not starve, logs do not grow for ever. */
class BuildLimitsTest(@Autowired private val logs: BuildLogs) : ProgrammingTest() {

    private fun pushOnce(repository: UUID, user: LoggedInUser = student, content: String = "1"): Git {
        val git = Git.clone(url(repository, token(repository, user)))
        git.commit("src/a" to content)
        assertThat(git.push().exitCode).isZero()
        return git
    }

    private fun handIns(repository: UUID) =
        jdbc.sql("select count(*) from programming.submission where repository_id = :r").param("r", repository).query(Int::class.java).single()

    private fun rebuildAll(exercise: UUID) = api.asUser(admin).document("""mutation { rebuildProgrammingExercise(assessmentId: "$exercise") }""").execute()
        .path("rebuildProgrammingExercise").entity(Int::class.java).get()

    @Test
    fun `no build request takes the only hand-in from a student who has not pushed`() {
        val exercise = readyExercise()
        update(exercise, "policy: LOCK, policyLimit: 1").errors().verify()
        val repository = start(exercise).repository

        for (staff in listOf(tutor, admin)) requestBuild(repository, staff).errors().satisfy {
            assertThat(it.single().message).contains("This student has not handed in anything yet.")
        }
        for ((owner, own) in listOf(student to repository, tutor to start(exercise, tutor).repository)) {
            requestBuild(own, owner).errors().satisfy { assertThat(it.single().message).contains("Nothing has been pushed") }
        }
        assertThat(rebuildAll(exercise)).describedAs("build all again").isZero()
        assertThat(handIns(repository)).isZero()
        assertThat(queue.claim("test")).isNull()

        val git = pushOnce(repository)
        finishBuild(passed = listOf("a"))
        requestBuild(repository, tutor).errors().verify()
        assertThat(rebuildAll(exercise)).isEqualTo(1)
        assertThat(handIns(repository)).describedAs("building a hand-in again makes no second one").isEqualTo(1)
        git.commit("src/a" to "2")
        assertThat(git.push().output).contains("All 1 allowed hand-ins are used")
    }

    @Test
    fun `after the due date only staff can have an unrecorded push built`() {
        val exercise = readyExercise(extra = """dueDate: "${OffsetDateTime.now().plusHours(1)}"""")
        val repository = start(exercise).repository
        pushUnrecorded(repository)
        jdbc.sql("update programming.exercise set due_date = now() - interval '1 minute'").update()

        requestBuild(repository, student).errors().satisfy { assertThat(it.single().message).contains("due date") }
        assertThat(handIns(repository)).isZero()
        requestBuild(repository, tutor).errors().verify()
        assertThat(handIns(repository)).isEqualTo(1)
    }

    @Test
    fun `rebuilds keep a share of the claims, and a new staff build comes before waiting students`() {
        val exercise = readyExercise("a")
        val mine = start(exercise).repository
        pushOnce(mine)
        finishBuild(passed = listOf("a"))
        assertThat(rebuildAll(exercise)).isEqualTo(1)
        val other = start(exercise, otherStudent).repository
        pushOnce(other, otherStudent)
        // a flood: the same push waits again after every claim
        fun claimed(): UUID {
            val job = queue.claim("test")!!.jobId
            val repository = jdbc.sql("select s.repository_id from programming.build_job j join programming.submission s on s.id = j.submission_id where j.id = :id")
                .param("id", job).query(UUID::class.java).single()
            if (repository != mine) jdbc.sql("update programming.build_job set state = 'QUEUED', queued_at = now() - interval '1 hour' where id = :id").param("id", job).update()
            return repository
        }
        assertThat(List(5) { claimed() }).describedAs("one of five claims goes to the rebuild").containsOnlyOnce(mine).contains(other)

        val solution = repository(exercise, ProgrammingRepositoryKind.SOLUTION)
        pushOnce(solution, admin)
        assertThat(claimed()).describedAs("the staff build, though the student has waited for an hour").isEqualTo(solution)
    }

    @Test
    fun `only the logs of the newest hand-ins of a participation and of its best one are kept`() {
        val exercise = readyExercise("a")
        val repository = start(exercise).repository
        val git = Git.clone(url(repository, token(repository)))
        repeat(3) { version ->
            git.commit("src/a" to "version $version")
            assertThat(git.push().exitCode).isZero()
            finishBuild(passed = if (version == 0) listOf("a") else emptyList(), failed = if (version == 0) emptyList() else listOf("a"))
        }
        // logs of this participation only; the solution and template builds have no participation and are never pruned
        fun ownLogs() = jdbc.sql(
            """select distinct s.pushed_at from programming.build_log l
               join programming.build_job j on j.id = l.job_id
               join programming.submission s on s.id = j.submission_id
               join programming.participation p on p.id = s.participation_id where p.repository_id = :r order by 1""",
        ).param("r", repository).query(OffsetDateTime::class.java).list()
        val all = ownLogs()
        assertThat(all).describedAs("three hand-ins left logs").hasSize(3)

        logs.keepNewest(0)
        assertThat(ownLogs()).describedAs("no limit").hasSize(3)
        logs.keepNewest(1)
        assertThat(ownLogs()).describedAs("the best and the newest hand-in keep their logs").containsExactly(all.first(), all.last())
    }

    @Test
    fun `the deployment decides how long a clone address is valid`() {
        val saved = mockk<GitTokenRepository> {
            every { findByUserIdAndExerciseIdAndRevokedAtIsNull(any(), any()) } returns emptyList()
            every { save(any()) } answers { firstArg() }
        }
        val tokens = GitTokens(ProgrammingProperties(git = ProgrammingProperties.Git(ideTokenDays = 7)), saved)
        fun days(purpose: TokenPurpose) = Duration.between(OffsetDateTime.now(), tokens.issue(student.id, course, null, purpose).expiresAt.plusMinutes(1)).toDays()
        assertThat(TokenPurpose.entries.associateWith(::days)).isEqualTo(mapOf(TokenPurpose.CLONE to 180L, TokenPurpose.STAFF to 90L, TokenPurpose.IDE to 7L))
        assertThatThrownBy { ProgrammingProperties.Git(staffTokenDays = 1) }.hasMessageContaining("at least 3")
    }
}
