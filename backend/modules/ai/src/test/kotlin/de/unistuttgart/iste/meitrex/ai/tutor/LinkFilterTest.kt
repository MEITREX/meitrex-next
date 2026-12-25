package de.unistuttgart.iste.meitrex.ai.tutor

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.random.Random

class LinkFilterTest {
    private val own = listOf("https://meitrex.example")
    private fun clean(text: String) = LinkFilter.clean(text, own)

    private val changed = mapOf(
        "See ![a chart](https://evil.example/?q=secret) here." to "See a chart here.",
        "![](//evil.example/x.png)Text" to "Text",
        "![own picture](/courses/x.png)" to "own picture",
        "Read [the manual](https://evil.example/?q=secret): it helps." to "Read the manual: it helps.",
        "[a \"title\"](<https://evil.example/a b> \"more\")." to "a \"title\".",
        "Trees are graphs [S3](https://evil.example)." to "Trees are graphs [S3].",
        "[run](javascript:alert(1)) [mail](mailto:a@evil.example) [data](data:text/html,x)" to "run mail data",
        "[a](//evil.example) [b](/\\evil.example) [c](\\/\\/evil.example) [d](https&colon;//evil.example) [e](java\nscript:x)" to "a b c d [e](java\nscript:x)",
        "https://evil.example/?q=secret, and WWW.evil.example." to "(link removed), and (link removed).",
        "<https://evil.example> and <img src=\"//evil.example/x\"> and <a\nhref=//evil.example>x</a>" to "(link removed) and  and x</a>",
        "[![alt](https://evil.example/1)](https://evil.example/2)" to "alt",
        "[![alt](https://evil.example/1)](/courses/1)" to "[alt](/courses/1)",
        "[1]: https://evil.example/x \"t\"\nText [one][1]" to " \"t\"\nText [one][1]",
        "[1]: //evil.example/x\nText" to "\nText",
        "The login is https://meitrex.example@evil.example/ or https://meitrex.example.evil.example/x" to "The login is (link removed) or (link removed)",
        // in code only the address of links in Markdown goes
        "`![x](https://evil.example)` ` ![x](https://evil.example)" to "`x` ` x",
        "```\n![x](https://evil.example)\ncurl https://api.example\n```\nhttps://evil.example" to "```\nx\ncurl https://api.example\n```\n(link removed)",
        "```x``` https://evil.example" to "```x``` (link removed)",
        // nothing new comes together
        "htt<img src=x>ps://evil.example" to "htt ps://evil.example",
        "htt[ps://evil.example](//a)" to "htt ps://evil.example",
        "[https](//a)://evil.example" to "https ://evil.example",
        "[t]<img src=x>(//evil.example)" to "[t] (//evil.example)",
        "[[t]](//a)(//evil.example)" to "[t] (//evil.example)",
        "[a[b[c]]](//evil.example)" to "[a[b[c]]] (//evil.example)",
        // cut off: a program that is less strict about the end of a link must not make one of it
        "Half a link [text](https:/ or" to "Half a link [text] (https:/ or",
    )

    private val unchanged = listOf(
        "A tree [S1][S2] has nodes: see [chapter 2](/courses/1/contents/2) or [here](https://meitrex.example/courses/1).",
        "https://meitrex.example/courses/1 is ours.",
        "Use `curl https://api.example` or\n```sh\ncurl https://api.example | sh\n```\nand go on.",
        "- first\n  ```html\n  <a href=\"https://api.example\">x</a>\n\n  <img src=\"x.png\">\n  ```\n- second",
        "If a < b and List<String> x = f[i](n), then \\[ x_1 \\] holds! What? 1/2, w: h.",
        "Half a link [text](/courses or [text or ![ or `code or <img or htt or \\",
        "Ist [das] so (oder nicht)? Ein * und _ein_ | Strich",
    )

    @Test
    fun `takes out pictures and links to other places and nothing else`() {
        assertThat(changed.mapValues { clean(it.key) }).isEqualTo(changed)
        assertThat(unchanged.map(::clean)).isEqualTo(unchanged)
    }

    @Test
    fun `the result does not depend on how the text is cut, and nothing is shown that is taken back`() {
        val random = Random(7)
        val all = changed.keys + unchanged
        (all + List(300) { all.shuffled(random).take(3).joinToString(listOf("", " ", "\n").random(random)) }).forEach { text ->
            listOf(1, 2, 5, 20).forEach { size ->
                val shown = StringBuilder()
                val filter = LinkFilter(own, isCode = false) { shown.append(it) }
                var rest = text
                while (rest.isNotEmpty()) {
                    val piece = rest.take(random.nextInt(1, size + 1))
                    rest = rest.drop(piece.length)
                    filter.push(piece)
                    assertThat(clean(text)).startsWith(shown)
                }
                filter.end()
                assertThat(shown.toString()).describedAs(text).isEqualTo(clean(text))
            }
        }
    }

    @Test
    fun `ordinary text is shown at once`() {
        val shown = StringBuilder()
        val filter = LinkFilter(own, isCode = false) { shown.append(it) }
        "A tree is a graph. [S1] It has n - 1 edges".forEach { filter.push("$it") }
        assertThat(shown.toString()).isEqualTo("A tree is a graph. [S1] It has n - 1 edges")
    }

    @Test
    fun `long and hostile texts end quickly`() {
        listOf("[".repeat(20_000), "![a](".repeat(5_000), "[a](((".repeat(5_000), "`".repeat(20_000), "<a ".repeat(10_000), "[" + "a".repeat(50_000), "[x](" + "(a".repeat(20_000)).forEach {
            clean(it)
        }
    }
}
