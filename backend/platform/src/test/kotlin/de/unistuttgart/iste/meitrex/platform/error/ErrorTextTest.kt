package de.unistuttgart.iste.meitrex.platform.error

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.validation.BindException
import java.sql.SQLException

class ErrorTextTest {
    private fun describe(ex: Exception) = describe(ex, "test").build().let { it.message + " " + it.extensions }

    @Test
    fun `a client learns nothing about the inside`() {
        val statement = SQLException("ERROR: null value in column \"secret\" of relation \"account\"", "23502")
        assertThat(describe(DataIntegrityViolationException("could not execute insert into account", statement)))
            .contains("Something went wrong", "reference").doesNotContain("account", "column", "Violation")
    }

    @Test
    fun `mistakes of the request are not errors of ours`() {
        val zero = DataIntegrityViolationException("insert", SQLException("ERROR: invalid byte sequence for encoding \"UTF8\": 0x00", "22021"))
        assertThat(describe(zero)).contains("character that cannot be saved").doesNotContain("reference", "UTF8")
        assertThat(describe(BindException("not a UUID", "UUID"))).contains("wrong form").doesNotContain("reference", "not a UUID")
        // what Hibernate says when two requests delete the same thing
        assertThat(describe(OptimisticLockingFailureException("delete from course.membership"))).contains("just been changed").doesNotContain("reference", "membership")
    }
}
