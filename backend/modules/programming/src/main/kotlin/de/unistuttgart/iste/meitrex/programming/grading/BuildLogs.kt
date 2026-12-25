package de.unistuttgart.iste.meitrex.programming.grading

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.programming.build.BuildConfig
import de.unistuttgart.iste.meitrex.programming.json
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import tools.jackson.module.kotlin.readValue
import java.util.UUID

private const val MAX_STUDENT_LOG = 256 * 1024
private const val MAX_STAFF_LOG = 2 * 1024 * 1024

private const val TIMED_OUT = "The build took too long and was stopped. Look for loops that never end.\n"
private const val TOO_LARGE = "Some output was too large and was left out. Print less.\n"
private const val NO_RESULTS =
    "The tests ended without results. The program may have ended itself, or used too many processes or too much memory.\n"

/** Build output. Students get only what a failed phase marked for them printed: the output of tests can contain the tests. */
@Repository
class BuildLogs(private val jdbc: JdbcClient) {
    private enum class Audience { STUDENT, STAFF }

    fun store(jobId: UUID, build: BuildProtocol.Result) {
        val config = json.readValue<BuildConfig>(
            jdbc.sql("select config from programming.build_job where id = :id").param("id", jobId).query(String::class.java).single(),
        )
        val timeout = if (build.outcome == BuildProtocol.Outcome.TIMED_OUT) TIMED_OUT else ""
        insert(jobId, Audience.STUDENT, forStudents(config, build), MAX_STUDENT_LOG)
        insert(jobId, Audience.STAFF, timeout + build.phases.joinToString("\n", transform = ::text), MAX_STAFF_LOG)
    }

    /** Empty if tests can speak for themselves; otherwise it says why there are none. */
    private fun forStudents(config: BuildConfig, build: BuildProtocol.Result): String = buildList {
        val phases = config.phases.associateBy { it.name }
        if (build.outcome == BuildProtocol.Outcome.TIMED_OUT) add(TIMED_OUT)
        for (result in build.phases.filter { it.exitCode != 0 }) {
            val phase = phases[result.name] ?: continue
            if (phase.studentLog) add(text(result))
            else if (result.exitCode != null && phase.resultPaths.isEmpty()) {
                add((phase.studentMessage ?: "The step \"${phase.name}\" failed. Its output is shown to your lecturers only.") + "\n")
            }
        }
        if (build.truncated && build.outcome != BuildProtocol.Outcome.TIMED_OUT && build.phases.size == config.phases.size) add(TOO_LARGE)
        if (isEmpty() && build.outcome == BuildProtocol.Outcome.BUILD_FAILED) add(NO_RESULTS)
    }.joinToString("\n")

    private fun text(phase: BuildProtocol.PhaseResult) = "== ${phase.name}: ${phase.exitCode?.let { "exit code $it" } ?: "stopped"}\n${phase.log}"

    private fun insert(jobId: UUID, audience: Audience, content: String, max: Int) {
        if (content.isEmpty()) return
        jdbc.sql("insert into programming.build_log (job_id, audience, content) values (:job, :audience, :content)")
            .param("job", jobId).param("audience", audience.name).param("content", content.storable().take(max)).update()
    }

    fun read(jobIds: Collection<UUID>, forStaff: Boolean): Map<UUID, String> =
        jdbc.sql("select job_id, content from programming.build_log where job_id in (:ids) and audience = :audience")
            .param("ids", jobIds).param("audience", (if (forStaff) Audience.STAFF else Audience.STUDENT).name)
            .query { row, _ -> row.getObject("job_id", UUID::class.java) to row.getString("content") }.list().toMap()
}

/** Postgres cannot store the NUL character. */
internal fun String.storable() = replace("\u0000", "")
