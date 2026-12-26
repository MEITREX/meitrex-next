package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.programming.build.BuildQueue
import de.unistuttgart.iste.meitrex.programming.exercise.ExerciseService
import de.unistuttgart.iste.meitrex.programming.exercise.PushService
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import de.unistuttgart.iste.meitrex.programming.git.RepositoryRemoval
import de.unistuttgart.iste.meitrex.programming.grading.BuildLogs
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class Maintenance(
    private val properties: ProgrammingProperties,
    private val queue: BuildQueue,
    private val pushes: PushService,
    private val exercises: ExerciseService,
    private val grading: GradingService,
    private val storage: GitStorage,
    private val removal: RepositoryRemoval,
    private val settings: SettingsService,
    private val logs: BuildLogs,
    private val jdbc: JdbcClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val isOn get() = properties.enabled && properties.maintenance

    @Scheduled(fixedDelay = 15_000, initialDelay = 15_000)
    fun recoverBuilds() {
        if (isOn) queue.recoverExpired()
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    fun everyMinute() {
        if (!isOn) return
        attempt("delete repositories") { removal.run() }
        attempt("record missed pushes") { pushes.recordMissed() }
        attempt("publish problem statements") { exercises.publishReleasedStatements() }
        attempt("announce new exercises") { exercises.announceNew() }
        attempt("complete results") { grading.completeResults() }
        attempt("release results") { grading.releaseDueResults() }
    }

    @Scheduled(cron = "0 30 3 * * *")
    fun nightly() {
        if (!isOn) return
        attempt("delete old logs") { deleteOldLogs() }
        attempt("keep only recent logs per participation") { logs.keepNewest(settings.get(ProgrammingSettings.KEPT_LOGS)) }
        attempt("delete old tokens") { jdbc.sql("delete from programming.git_token where expires_at < now()").update() }
        // two weeks and more, because garbage collection keeps younger objects
        jdbc.sql("select distinct repository_id from programming.submission where pushed_at > now() - interval '20 days'").query(UUID::class.java).list().filterNotNull()
            .forEach { id -> attempt("clean up repository $id") { storage.collectGarbage(id) } }
    }

    private fun deleteOldLogs() {
        jdbc.sql(
            """delete from programming.build_log l using programming.build_job j
               where j.id = l.job_id and j.finished_at < now() - make_interval(days => :days)""",
        ).param("days", settings.get(ProgrammingSettings.LOG_DAYS)).update()
    }

    /** What goes wrong in one task or course must not hold up the others. */
    private fun attempt(task: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            log.error("Could not {}", task, e)
        }
    }
}
