package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Path
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

/** Of the elements in a file. JUnit XML needs four; a file with more is made to break the parser. */
private const val MAX_DEPTH = 50
private const val MAX_NAME = 1_000

/** [truncated] means that a file could not be read. With a [problem] there are more results than allowed: which of them are real cannot be said. */
class TestResults(val tests: List<BuildProtocol.Test>, val truncated: Boolean, val problem: String? = null, val tooMany: Boolean = false)

/** Reads JUnit XML from an archive that student code may have produced. Entry names are only compared, never used as paths. */
fun readResults(archive: ByteArray, paths: List<String>, archiveTruncated: Boolean, limits: AgentProperties = AgentProperties()): TestResults {
    // as large as a whole archive, because output in one file can be long; still needed, since a sparse entry can be larger than its archive
    val maxFile = limits.maxResultsMb * 1024 * 1024
    val matchers = paths.map { FileSystems.getDefault().getPathMatcher("glob:$it") }
    val tests = mutableListOf<BuildProtocol.Test>()
    var truncated = false
    var files = 0
    try {
        TarArchiveInputStream(ByteArrayInputStream(archive)).use { tar ->
            generateSequence { tar.nextEntry }.forEach { entry ->
                val path = Path.of(entry.name.removePrefix("./"))
                if (!entry.isFile || entry.isLink || entry.isSymbolicLink || matchers.none { it.matches(path) }) return@forEach
                if (++files > limits.maxResultFiles) return tooMany("${limits.maxResultFiles} files with test results")
                if (entry.size > maxFile || !JUnitXml.read(tar.readNBytes(maxFile), tests)) truncated = true
                if (tests.size > BuildProtocol.MAX_TESTS) return tooMany("${BuildProtocol.MAX_TESTS} test results")
            }
        }
    } catch (_: IOException) {
        truncated = true
    } catch (_: IllegalArgumentException) {
        truncated = true // a file name that is not a path
    }
    if (archiveTruncated) return TestResults(emptyList(), truncated, "The files with test results are too large.")
    return TestResults(tests, truncated)
}

private fun tooMany(what: String) = TestResults(emptyList(), truncated = false, "There are more than $what.", tooMany = true)

/** Streaming parser: no DTD, no entities, bounded depth and lengths. */
object JUnitXml {
    private val factory: XMLInputFactory = XMLInputFactory.newDefaultFactory().apply {
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false)
        setXMLResolver { _, _, _, _ -> throw XMLStreamException("External content is not allowed") }
    }

    /** Appends the tests of one file; false if the file is broken or refused. Tests read before the problem are not used. */
    fun read(xml: ByteArray, target: MutableList<BuildProtocol.Test>): Boolean {
        val found = mutableListOf<BuildProtocol.Test>()
        try {
            val reader = factory.createXMLStreamReader(ByteArrayInputStream(xml))
            val suites = ArrayDeque<String>()
            var depth = 0
            while (reader.hasNext()) {
                when (reader.next()) {
                    XMLStreamConstants.DTD, XMLStreamConstants.ENTITY_REFERENCE -> return false
                    XMLStreamConstants.START_ELEMENT -> {
                        if (++depth > MAX_DEPTH) return false
                        when (reader.localName) {
                            "testsuite" -> suites += reader.attribute("name").orEmpty()
                            "testcase" -> {
                                // one more than allowed is enough to notice it
                                if (target.size + found.size > BuildProtocol.MAX_TESTS) break
                                found += readTest(reader, suites)
                                depth--
                            }
                        }
                    }
                    XMLStreamConstants.END_ELEMENT -> {
                        depth--
                        if (reader.localName == "testsuite") suites.removeLastOrNull()
                    }
                }
            }
        } catch (_: XMLStreamException) {
            return false
        }
        target += found
        return true
    }

    private fun readTest(reader: XMLStreamReader, suites: List<String>): BuildProtocol.Test {
        // class and method, because two classes may have methods with the same name; without a class the innermost suite
        val group = reader.attribute("classname")?.substringAfterLast('.')?.ifBlank { null } ?: suites.lastOrNull()?.ifBlank { null }
        val name = listOfNotNull(group, reader.attribute("name")?.ifBlank { null } ?: "test").joinToString(".").take(MAX_NAME)
        val duration = reader.attribute("time")?.replace(",", "")?.toDoubleOrNull()?.takeIf { it in 0.0..100_000.0 }?.let { (it * 1000).toInt() }
        var outcome = BuildProtocol.TestOutcome.PASSED
        var message: String? = null
        var depth = 1
        while (depth > 0) {
            when (reader.next()) {
                XMLStreamConstants.DTD, XMLStreamConstants.ENTITY_REFERENCE -> throw XMLStreamException("Entities are not allowed")
                XMLStreamConstants.START_ELEMENT -> {
                    if (++depth > MAX_DEPTH) throw XMLStreamException("Too deep")
                    when (reader.localName) {
                        "failure", "error" -> {
                            outcome = BuildProtocol.TestOutcome.FAILED
                            message = message ?: reader.attribute("message") ?: ""
                        }
                        "skipped" -> if (outcome == BuildProtocol.TestOutcome.PASSED) outcome = BuildProtocol.TestOutcome.SKIPPED
                    }
                }
                XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA ->
                    // the text is a stack trace; it is only of use if there is no message
                    if (message?.isEmpty() == true && depth > 1 && !reader.isWhiteSpace) message = reader.text.trim()
                XMLStreamConstants.END_ELEMENT -> depth--
            }
        }
        return BuildProtocol.Test(name, outcome, message?.take(BuildProtocol.MAX_MESSAGE_LENGTH), duration)
    }

    private fun XMLStreamReader.attribute(name: String): String? = getAttributeValue(null, name)
}
