package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.UUID

class PostTextTest {
    private val course = UUID.randomUUID()
    private val settings = mockk<SettingsService> {
        every { get(MediaSettings.PROFANITY_FILTER, course) } returns true
        every { get(MediaSettings.MAX_MENTIONS, course) } returns 1
    }
    private val text = PostText(settings)

    private fun clean(html: String) = text.content(html, course)

    @ParameterizedTest
    @ValueSource(
        strings = [
            "<p>a <strong>b</strong> <em>c</em> <u>d</u> <s>e</s><br>1 &lt; 2 &amp; 3</p><ol start=\"3\"><li><p>x</p></li></ol>",
            "<pre><code class=\"language-kotlin\">fun f() {\n    x()\n\n}</code></pre>",
            "<p><span data-type=\"mention\" class=\"mention\" data-id=\"8b5a\" data-label=\"Ann\">@Ann</span></p>",
        ],
    )
    fun `keeps what the editor produces`(html: String) {
        assertThat(clean(html)).isEqualTo(html)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "x<script>alert(1)</script>", "x<img src=x onerror=alert(1)>", "<p onclick=\"alert(1)\">x</p>",
            "<a href=\"javascript:alert(1)\">x</a>", "<a href=\"java&#10;script:alert(1)\">x</a>", "x<iframe src=\"https://evil\"></iframe>",
            "<p style=\"position:fixed\">x</p>", "x<svg onload=alert(1)>", "x<style>p{}</style>", "<span class=\"fixed inset-0\">x</span>",
        ],
    )
    fun `removes everything else`(html: String) {
        assertThat(clean(html)).contains("x").doesNotContainIgnoringCase("alert", "script", "style", "evil", "svg", "fixed", "img", "onclick")
    }

    @Test
    fun `links open without telling where they came from`() {
        assertThat(clean("<a href=\"https://example.org\" target=\"_blank\">x</a>"))
            .isEqualTo("<a href=\"https://example.org\" rel=\"noopener noreferrer nofollow\">x</a>")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "<p></p>", "<p>&nbsp; </p>", "<script>x</script>"])
    fun `rejects posts without text`(html: String) {
        assertThatThrownBy { clean(html) }.isInstanceOf(InvalidInputException::class.java)
    }

    @Test
    fun `censors words, not markup, and keeps the rest in place`() {
        assertThat(clean("<p>Du bist ein Arschloch.</p>")).isEqualTo("<p>Du bist ein *********.</p>")
        assertThat(clean("<p>Größe, Maß & Co.: you a\$\$hole!</p>")).isEqualTo("<p>Größe, Maß &amp; Co.: you *******!</p>")
        assertThat(clean("<p>Das ist Scheiße</p>")).isEqualTo("<p>Das ist *******</p>")
        assertThat(clean("<p>You are a good person. Klassen, Assessment, Schwanzlurch</p>")).doesNotContain("*")
        assertThat(clean("<p>Arschlooooch, fiiiick, Assssshole</p>")).isEqualTo("<p>************, *******, **********</p>")
        assertThat(clean("<p>Rapping, sooooo gut, Klassse, aaaah, Schifffahrt</p>")).doesNotContain("*")
        every { settings.get(MediaSettings.PROFANITY_FILTER, course) } returns false
        assertThat(clean("<p>Arschloch</p>")).doesNotContain("*")
    }

    @Test
    fun `finds phrases and accented words`() {
        val filter = ProfanityFilter(listOf("vögeln", "bad old phrase"))
        assertThat(filter.censor("Zum Vögeln: a bad, OLD phrase; an old phrase")).isEqualTo("Zum ******: a ***, *** ******; an old phrase")
    }
}
