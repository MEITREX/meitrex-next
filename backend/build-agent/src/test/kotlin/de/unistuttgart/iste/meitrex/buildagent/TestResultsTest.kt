package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol.TestOutcome
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import kotlin.io.path.writeText

class TestResultsTest {
    private fun parse(xml: String) = mutableListOf<BuildProtocol.Test>().let { JUnitXml.read(xml.toByteArray(), it) to it }

    private fun tar(vararg files: Pair<TarArchiveEntry, String>): ByteArray = ByteArrayOutputStream().also { bytes ->
        TarArchiveOutputStream(bytes).use { tar ->
            files.forEach { (entry, content) ->
                if (entry.isFile && !entry.isSymbolicLink) entry.size = content.length.toLong()
                tar.putArchiveEntry(entry)
                if (entry.size > 0) tar.write(content.toByteArray())
                tar.closeArchiveEntry()
            }
        }
    }.toByteArray()

    private fun file(name: String, vararg tests: String) =
        TarArchiveEntry(name) to "<testsuite name='s'>${tests.joinToString("") { "<testcase name='$it'/>" }}</testsuite>"

    @Test
    fun `reads what Gradle, Maven and pytest write`() {
        val (complete, tests) = parse(
            """<?xml version="1.0"?><testsuites><testsuite name="suite" tests="4">
                 <properties><property name="x" value="y"/></properties>
                 <testcase classname="exercise.SortTest" name="sorts()" time="0.012"/>
                 <testcase classname="exercise.SortTest" name="fails()" time="1,234.5"><failure message="expected 1 &lt; 2" type="E">stack trace</failure><system-out>noise</system-out></testcase>
                 <testcase classname="tests.test_sort" name="test_error"><error>first
                 second</error></testcase>
                 <testcase name="skipped"><skipped message="later"/></testcase>
                 <system-out>text</system-out></testsuite></testsuites>""",
        )
        assertThat(complete).isTrue()
        assertThat(tests).extracting<String> { it.name }.containsExactly("SortTest.sorts()", "SortTest.fails()", "test_sort.test_error", "suite.skipped")
        assertThat(tests).extracting<TestOutcome> { it.outcome }.containsExactly(TestOutcome.PASSED, TestOutcome.FAILED, TestOutcome.FAILED, TestOutcome.SKIPPED)
        assertThat(tests[0].durationMs).isEqualTo(12)
        assertThat(tests[1].message).isEqualTo("expected 1 < 2")
        assertThat(tests[2].message).startsWith("first")
    }

    @Test
    fun `refuses documents that load or define anything`() {
        val secret = Files.createTempFile("secret", null).apply { writeText("the secret") }
        val documents = listOf(
            """<!DOCTYPE t [<!ENTITY x SYSTEM "${secret.toUri()}">]><testsuite><testcase name="a"><failure message="m">&x;</failure></testcase></testsuite>""",
            """<!DOCTYPE t [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;">]><testsuite><testcase name="&b;"/></testsuite>""",
            """<!DOCTYPE t SYSTEM "http://127.0.0.1:1/x.dtd"><testsuite><testcase name="a"/></testsuite>""",
            "<testsuite>".repeat(60) + "<testcase name='a'/>" + "</testsuite>".repeat(60),
            "<testsuite><testcase name='a'/><testcase name='b'>",
            "not xml",
        )
        for (document in documents) {
            val (complete, tests) = parse(document)
            assertThat(complete).describedAs(document.take(60)).isFalse()
            assertThat(tests).describedAs(document.take(60)).isEmpty()
        }
    }

    @Test
    fun `takes only regular files with matching paths`() {
        val link = TarArchiveEntry("results/link.xml", TarConstants.LF_SYMLINK).apply { linkName = "/etc/passwd" } to ""
        val archive = tar(
            file("./results/a.xml", "a"), file("results/deep/b.xml", "b"), file("other/c.xml", "c"), file("../results/d.xml", "d"), link,
            TarArchiveEntry("results/evil.xml") to "<!DOCTYPE x []><testsuite/>",
        )
        val results = readResults(archive, listOf("results/*.xml"), archiveTruncated = false)
        assertThat(results.tests.map { it.name }).containsExactly("s.a")
        assertThat(results.truncated).describedAs("one file was refused").isTrue()
        assertThat(readResults(archive, listOf("results/**.xml"), false).tests.map { it.name }).containsExactly("s.a", "s.b")
    }

    @Test
    fun `more results than allowed are not cut but refused`() {
        fun refused(archive: ByteArray, truncated: Boolean = false, tooMany: Boolean = true) = readResults(archive, listOf("results/*.xml"), truncated).let {
            assertThat(it.problem).isNotNull()
            assertThat(it.tests).isEmpty()
            assertThat(it.tooMany).describedAs("staff are told").isEqualTo(tooMany)
        }
        val archive = tar(file("results/a.xml", "a"), file("results/b.xml", *Array(6000) { "t$it" }))
        refused(archive)
        refused(archive.copyOf(1600), truncated = true, tooMany = false)
        refused(tar(*Array(201) { file("results/$it.xml", "t$it") }))
        assertThat(readResults(tar(*Array(200) { file("results/$it.xml", "t$it") }), listOf("results/*.xml"), false).tests).hasSize(200)
        assertThat(readResults(tar(*Array(201) { file("results/$it.xml", "t$it") }), listOf("results/*.xml"), false, AgentProperties(maxResultFiles = 300)).tests).hasSize(201)
    }

    @Test
    fun `output is limited`() {
        val output = LimitedOutput(10)
        output.write("0123456789abc".toByteArray())
        output.write('x'.code)
        assertThat(output.text()).startsWith("0123456789\n").contains("truncated")
    }
}
