package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.platform.settings.ComputedPublicSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import java.util.UUID

class HelpTest {
    private val course = UUID.randomUUID()
    private val otherCourse = UUID.randomUUID()
    private var isOff: (key: String, courseId: UUID?) -> Boolean = { _, _ -> false }
    private val help = Help(
        mockk<SettingsService> { every { all } returns emptyList() },
        Help.SWITCHES.keys.map { settingKey ->
            object : ComputedPublicSetting {
                override val key = settingKey
                override fun value(courseId: UUID?) = !isOff(key, courseId)
            }
        },
    )

    @Test
    fun `every page of the manual is plain text`() {
        val files = Path.of("../../../docs/guide/student").toFile().list()!!.filter { it.endsWith(".md") }.map { it.removeSuffix(".md") }
        assertThat(help.topics).containsExactlyInAnyOrderElementsOf(files).containsAll(Help.PAGE_SWITCHES.keys)
        for (topic in help.topics) {
            val page = help.page(topic, listOf(course))!!
            assertThat(page).describedAs(topic).startsWith("# ").doesNotContain("](", ":::", "<img", "<div", ".webp", ".md", "\n\n\n").hasSizeLessThan(8000)
            assertThat(Regex("\\(topic ([^)]*)\\)").findAll(page).map { it.groupValues[1] }.toList()).describedAs(topic).allMatch { it in help.topics }
        }
    }

    @Test
    fun `removes what only the site understands and keeps code`() {
        val page = """
            ---
            title: X
            ---
            # Title

            ![Picture](/guide/x.webp)

            See [the
            scores](skills-and-scores.md#power), [below](#below), [Rules](../../concepts/rules.md) and [Git](https://git-scm.com/).

            <div style="a: b">
              <img src="/x.webp" alt="y">
            </div>

            ::: warning Take care
            It is `List<String>`.
            :::

            ```text
            [a](b) <c>


            ```
        """.trimIndent()
        assertThat(Help.withoutSiteSyntax(page)).isEqualTo(
            """
            # Title

            See the scores (topic skills-and-scores), below, "Rules" in the documentation and Git (https://git-scm.com/).

            **Take care**
            It is `List<String>`.

            ```text
            [a](b) <c>


            ```
            """.trimIndent(),
        )
    }

    @Test
    fun `says what is switched off instead of explaining it`() {
        isOff = { key, courseId -> key == "gamification.enabled" && courseId == course || key == "programming.ide.available" }

        assertThat(help.page("gamification", listOf(course))).startsWith("This is switched off here: points and games").doesNotContain("Leaderboards")
        assertThat(help.page("courses", listOf(course))).startsWith("Switched off here").contains("points and games", "EduIDE", "# Courses")
        assertThat(help.page("gamification", listOf(course, otherCourse))).contains("EduIDE", "# Points and games").doesNotContain("points and games (levels")
        assertThat(help.page("programming", emptyList())).contains("EduIDE", "# Programming exercises")
        assertThat(help.page("secrets", listOf(course))).isNull()
    }

    @Test
    fun `the settings exist`() {
        val known = JsonMapper().readTree(Path.of("../../../docs/reference/settings.json").toFile()).values().map { it.path("key").asString() }
        // the others are worked out by ComputedPublicSetting beans
        assertThat(known).containsAll(Help.SWITCHES.keys.filterNot { it.endsWith(".available") })
    }
}
