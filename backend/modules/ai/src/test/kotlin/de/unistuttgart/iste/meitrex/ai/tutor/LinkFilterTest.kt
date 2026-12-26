package de.unistuttgart.iste.meitrex.ai.tutor

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.random.Random

class LinkFilterTest {
    private val own = listOf("https://meitrex.example")
    private fun clean(text: String) = LinkFilter.clean(text, own)

    private val changed = mapOf(
        "See ![a chart](https://evil.example/?q=secret) here." to "See ! [a chart] (link removed) here.",
        "![](//evil.example/x.png)Text" to "! [] (//evil.example/x.png)Text",
        "![own picture](/courses/x.png)" to "! [own picture](/courses/x.png)",
        "Read [the manual](https://evil.example/?q=secret): it helps." to "Read [the manual] (link removed): it helps.",
        "Trees are graphs [S3](https://evil.example)." to "Trees are graphs [S3] (link removed).",
        "[run](javascript:alert(1)) [mail](mailto:a@evil.example)" to "[run] (javascript:alert(1)) [mail] (mailto:a@evil.example)",
        "[a](//evil.example) [b](/\\evil.example) [c](\\/\\/evil.example) [d](https&colon;//evil.example)" to
            "[a] (//evil.example) [b] (/\\evil.example) [c] (\\/\\/evil.example) [d] (https& colon;//evil.example)",
        "[a]( //evil.example) [b](/&sol;evil.example) [c](/\t/evil.example) [d](<//evil.example>)" to
            "[a] ( //evil.example) [b] (/& sol;evil.example) [c] (/\t/evil.example) [d] (< //evil.example>)",
        "https://evil.example/?q=secret, and WWW.evil.example." to "(link removed), and (link removed).",
        "https\\://evil.example https&#58;//evil.example https://${"a".repeat(3000)}!" to "(link removed) https& #58;//evil.example (link removed)!",
        "<https://evil.example> and <img src=\"//evil.example/x\"> and <a\nhref=//evil.example>x</a>" to
            "< (link removed)> and < img src=\"//evil.example/x\"> and < a\nhref=//evil.example>x</a>",
        "<img alt=\"${"a".repeat(2000)}\" src=//evil.example/x> <!-- <STYLE>" to "< img alt=\"${"a".repeat(2000)}\" src=//evil.example/x> < !-- < STYLE>",
        "[![alt](https://evil.example/1)](/courses/1)" to "[! [alt] (link removed)](/courses/1)",
        "[1]: https://evil.example/x \"t\"\nText [one][1]" to "[1] : (link removed) \"t\"\nText [one][1]",
        "[1]:\n//evil.example/x\n\n![one][1]" to "[1] :\n//evil.example/x\n\n! [one][1]",
        "The login is https://meitrex.example@evil.example/ or https://meitrex.example.evil.example/x or https://meitrex.example,@evil.example" to
            "The login is (link removed) or (link removed) or (link removed)",
        "[x](https://meitrex.example@evil.example/) [y](https://meitrex.example:80/)" to "[x] (link removed) [y] (link removed)",
        "```\ncurl https://api.example\n```\nhttps://evil.example" to "```\ncurl https://api.example\n```\n(link removed)",
        "Half a link [text](/courses or" to "Half a link [text] (/courses or",
        "Half a link [text](https:/ or" to "Half a link [text] (https:/ or",
        "htt<img src=x>ps://evil.example" to "htt< img src=x>ps://evil.example",
        "<\u0000img src=//evil.example>" to "< img src=//evil.example>",
        "[a](/x www.evil.example)" to "[a] (/x (link removed))",
        "```js ![x](//evil.example)\nX\n```" to "```js ! [x] (//evil.example)\nX\n```",
        "```\nint i;" to "```\nint i;\n```",
        "a\r```\r![x](//evil.example)" to "a```! [x] (//evil.example)",
    )

    /** What looks like code to one program and like a picture to another. */
    private val disputedCode = listOf(
        "````\n```\nX\n````", "~~~\n```\n~~~\nX\n```", "  ```\nfoo\n```\nX\n```", "- a\n  ```\nX\n  ```", "```\n```js\n```\nX\n```", "```x```\nX", "```a b\nX\n```", "```a`b\nX\n```",
        "> ```\nX\n```", "1. ```\nX\n```", "    ```\n    X\n    ```", "text `one\ntwo` X `", "`` ` `` X `", "\\`a` X `b`", "`a\\` X `", "| `a | `b` X` |", "\$`\$ X `", "\\(`\\) X `",
        "<div>\n```\nX\n```", "- <!--\n```\n-->\nX\n```", "\$\$\n```\n\$\$\nX\n```", "https://meitrex.example/` X `", "```\n~~~\n```\nX", "`a\n\nX`", "\t```\nX\n```",
    )

    private val unchanged = listOf(
        "A tree [S1][S2] has nodes: see [chapter 2](/courses/1/contents/2) or [here](https://meitrex.example/courses/1?a=1&b=2 \"Title\").",
        "https://meitrex.example/courses/1 is ours. So is https://meitrex.example.",
        "Use `curl https://api.example`, `<img src=\"x\">` or\n```sh\ncurl https://api.example | sh\n```\nand go on.",
        "- first\n  ```html\n  <a href=\"https://api.example\">x</a>\n\n  <img src=\"x.png\">\n  ```\n- second `a[i]: b`",
        "If a < b and List<String> x = f[i](n), then \\[ x_1 \\] holds! What? 1/2, w: h, Map<String, List<Integer>> && c, #include <stdio.h>.",
        "Half a link [text or ! or `code or < or htt or \\",
        "Ist [das] so (oder nicht)? Ein * und _ein_ | Strich",
    )

    @Test
    fun `takes out pictures and links to other places and nothing else`() {
        changed.forEach { (text, expected) -> assertThat(clean(text)).isEqualTo(expected) }
        unchanged.forEach { assertThat(clean(it)).isEqualTo(it) }
    }

    @Test
    fun `code that not every program sees as code is treated as text`() {
        disputedCode.forEach { text ->
            val cleaned = clean(text.replace("X", "![x](//evil.example/x) <img src=//evil.example/x>"))
            assertThat(cleaned).describedAs(text).contains("! [x] (//").contains("< img")
        }
    }

    @Test
    fun `a second time changes nothing`() {
        (changed.keys + unchanged + disputedCode).map(::clean).forEach { assertThat(clean(it)).isEqualTo(it) }
    }

    @Test
    fun `the result does not depend on how the text is cut, and nothing is shown that is taken back`() {
        val random = Random(7)
        val all = changed.keys + unchanged + disputedCode.map { it.replace("X", "<img src=//evil.example/x>") }
        (all + List(300) { all.shuffled(random).take(3).joinToString(listOf("", " ", "\n").random(random)) }).forEach { text ->
            listOf(1, 2, 5, 20).forEach { size ->
                val shown = StringBuilder()
                val filter = LinkFilter(own) { shown.append(it) }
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
        val filter = LinkFilter(own) { shown.append(it) }
        "A tree is a graph. [S1] It has n - 1 edges".forEach { filter.push("$it") }
        assertThat(shown.toString()).isEqualTo("A tree is a graph. [S1] It has n - 1 edges")
    }

    @Test
    fun `long and hostile texts end quickly`() {
        val texts = listOf("[", "![a](", "[a](((", "`", "<a ", "[x](" + "a".repeat(400), "https://a", "a", "!", "< ", "```\n   ", "https://a.example/ ", "\$", "&", " ", "\n", "www.")
        assertTimeoutPreemptively(Duration.ofSeconds(20)) {
            texts.forEach { part ->
                val filter = LinkFilter(own) {}
                part.repeat(200_000 / part.length).chunked(4).forEach(filter::push)
                filter.end()
            }
        }
    }
}
