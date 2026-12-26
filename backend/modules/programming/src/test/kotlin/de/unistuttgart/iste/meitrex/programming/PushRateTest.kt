package de.unistuttgart.iste.meitrex.programming

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** PRG-04: one participation cannot fill the database with hand-ins faster than anyone works. */
class PushRateTest : ProgrammingTest() {

    @Test
    fun `a correction right after a push is accepted, too many in a minute or a day are refused and leave nothing behind`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        settings.set(ProgrammingSettings.PUSHES_PER_MINUTE.key, 2, null)
        settings.set(ProgrammingSettings.PUSHES_PER_DAY.key, 5, null)
        val git = Git.clone(url(repository, token(repository)))
        var version = 0
        fun push(): Git.Outcome {
            git.commit("src/a" to "version ${version++}")
            return git.push()
        }

        repeat(2) { assertThat(push().exitCode).isZero() }
        assertThat(push()).satisfies({ assertThat(it.exitCode).isNotZero() }, { assertThat(it.output).contains("too fast") })

        jdbc.sql("update programming.submission set pushed_at = pushed_at - interval '2 minutes' where repository_id = :r").param("r", repository).update()
        repeat(2) { assertThat(push().exitCode).isZero() }
        settings.set(ProgrammingSettings.PUSHES_PER_MINUTE.key, 3, null) // at once
        assertThat(push().exitCode).isZero()
        jdbc.sql("update programming.submission set pushed_at = pushed_at - interval '2 minutes' where repository_id = :r").param("r", repository).update()
        assertThat(push()).satisfies({ assertThat(it.exitCode).isNotZero() }, { assertThat(it.output).contains("limit of 5 hand-ins") })
        assertThat(jdbc.sql("select count(*) from programming.submission where repository_id = :r").param("r", repository).query(Int::class.java).single()).isEqualTo(5)
    }
}
