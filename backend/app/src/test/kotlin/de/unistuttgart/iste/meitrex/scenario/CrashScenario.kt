package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

/** Has an application of its own, because it is stopped and started again. */
class CrashScenario {
    @Test
    fun `after a crash unfinished events are delivered again and nothing counts twice`() {
        Meitrex("crash", *SOON).use { app ->
            val lecturer = app.signIn("lecturer", "course-creator")
            val student = app.signIn("student")
            val courseId = lecturer.createCourse("Reliability")
            val chapterId = lecturer.createChapter(courseId, 1)
            val first = lecturer.createQuiz(chapterId, "First", questions = 2)
            val second = lecturer.createQuiz(chapterId, "Second", questions = 2)
            student.join(courseId)
            student.coursePage(courseId) // makes up the quests of the day
            app.settle()

            // a listener that fails when it commits: the attempt is stored, but not the progress
            app.jdbc.keepCopiesOfEvents()
            app.jdbc.execute("create function crash() returns trigger language plpgsql as 'begin raise exception ''crash''; end'")
            app.jdbc.execute("create constraint trigger crash after insert on content.progress_log deferrable initially deferred for each row execute function crash()")
            assertThat(student.answerQuiz(first)).isTrue()
            await().atMost(Duration.ofSeconds(10)).untilAsserted { assertThat(app.jdbc.unfinished()).singleElement().asString().contains("ContentEventListener", "FAILED") }
            assertThat(student.state(courseId).at("/coursesByIds/0/userProgress/progress").asDouble()).isZero()

            app.restart { database ->
                database.execute("drop trigger crash on content.progress_log")
                database.update("update platform.event_publication set status = 'PROCESSING'") // as a killed process leaves it
            }
            app.settle()
            assertThat(student.state(courseId).at("/coursesByIds/0/userProgress/progress").asDouble()).isEqualTo(50.0)

            // the other extreme: every listener has done its work, but the process dies before that is noted
            assertThat(student.answerQuiz(second)).isTrue()
            app.settle()
            val before = student.state(courseId)
            val rowsBefore = app.jdbc.rowsPerTable()
            assertThat(before.at("/coursesByIds/0/userProgress/progress").asDouble()).isEqualTo(100.0)
            app.restart { database ->
                assertThat(database.update("insert into platform.event_publication select * from event_copy on conflict do nothing")).isGreaterThan(5)
            }
            app.settle()
            assertThat(student.state(courseId)).isEqualTo(before)
            assertThat(app.jdbc.rowsPerTable()).isEqualTo(rowsBefore)
        }
    }

    /** Completed publications are deleted, so a trigger remembers what they looked like at first. */
    private fun JdbcTemplate.keepCopiesOfEvents() {
        execute("create table public.event_copy (like platform.event_publication including all)")
        execute("create function copy_event() returns trigger language plpgsql as 'begin insert into public.event_copy select new.* on conflict do nothing; return new; end'")
        execute("create trigger copy_event after insert on platform.event_publication for each row execute function copy_event()")
    }

    private fun JdbcTemplate.unfinished(): List<String> = queryForList("select listener_id || status from platform.event_publication", String::class.java).filterNotNull()

    /** Everything that is counted for a student. */
    private fun Client.state(courseId: UUID) = run(
        """query(${'$'}id: UUID!, ${'$'}user: UUID!, ${'$'}player: ID!, ${'$'}course: ID!, ${'$'}date: String!) {
             coursesByIds(ids: [${'$'}id]) {
               userProgress { progress }
               chapters { elements { contents { userProgressData { log { timestamp correctness } learningInterval } } } }
               skills { skillName skillLevels { understand { value log { newValue } } } }
               rewardScores { health { value } fitness { value } growth { value log { newValue } } power { value log { newValue } } }
               dailyQuests { quests { id completedCount completed } }
             }
             notifications(userId: ${'$'}user) { id }
             getUser(userID: ${'$'}player) { xpValue }
             inventoryForUser { unspentPoints }
             achievementsByCourseId(courseId: ${'$'}id) { id completed completedCount }
             getAllTimeCourseLeaderboards(courseID: ${'$'}course, date: ${'$'}date) { userScores { score } }
           }""",
        "id" to courseId, "course" to courseId, "user" to id, "player" to id, "date" to LocalDate.now().toString(),
    )

    private fun JdbcTemplate.rowsPerTable(): Map<String, Long?> = queryForList(
        """select format('%I.%I', schemaname, tablename) from pg_tables
           where schemaname not in ('pg_catalog', 'information_schema', 'public')""",
        String::class.java,
    ).filterNotNull().associateWith { queryForObject("select count(*) from $it", Long::class.java) }

    private companion object {
        /** By default the application waits for minutes before it regards an event as lost. */
        val SOON = arrayOf(
            "spring.modulith.events.staleness.check-interval" to "1s",
            "spring.modulith.events.staleness.published" to "3s",
            "spring.modulith.events.staleness.resubmitted" to "3s",
            "spring.modulith.events.staleness.processing" to "3s",
            "meitrex.events.retry-delay" to "1s",
        )
    }
}
