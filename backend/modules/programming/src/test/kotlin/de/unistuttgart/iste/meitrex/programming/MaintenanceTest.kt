package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.programming.exercise.ExerciseService
import de.unistuttgart.iste.meitrex.programming.exercise.PushService
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import de.unistuttgart.iste.meitrex.programming.git.RepositoryRemoval
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class MaintenanceTest {
    @Test
    fun `one failing task does not stop the others`() {
        val removal = mockk<RepositoryRemoval> { every { run() } throws IllegalStateException("broken") }
        val pushes = mockk<PushService> { every { recordMissed() } throws IllegalStateException("broken") }
        val exercises = mockk<ExerciseService> {
            every { publishReleasedStatements() } throws IllegalStateException("broken")
            every { announceNew() } throws IllegalStateException("broken")
        }
        val grading = mockk<GradingService>(relaxed = true)
        Maintenance(ProgrammingProperties(), mockk(), pushes, exercises, grading, mockk<GitStorage>(), removal, mockk(), mockk(), mockk()).everyMinute()
        verify { grading.releaseDueResults() }
    }

    @Test
    fun `an EduIDE that cannot work is refused at the start`() {
        fun configure(publicUrl: String, url: String, enabled: Boolean = true) =
            ProgrammingProperties(publicUrl = publicUrl, eduide = ProgrammingProperties.EduIde(enabled, url))
        assertThatThrownBy { configure("http://learn.example.org", "https://ide.example.org") }.hasMessageContaining("public-url")
        assertThatThrownBy { configure("https://learn.example.org", "") }.hasMessageContaining("eduide.url")
        assertThatCode { configure("https://learn.example.org", "https://ide.example.org") }.doesNotThrowAnyException()
        assertThatCode { configure("http://localhost:8080", "", enabled = false) }.doesNotThrowAnyException()
    }
}
