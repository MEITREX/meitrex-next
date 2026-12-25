package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.yaml.snakeyaml.Yaml
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.io.path.relativeTo

/** The build images; built on first use, which takes some minutes and needs the internet. */
object DockerImages {
    const val JAVA = "ghcr.io/meitrex/build-java:25"
    const val PYTHON = "ghcr.io/meitrex/build-python:3.14"
    const val SHELL = "busybox:1.38.0@sha256:850f8d5ddea5167d5818f023fbbf809d9dcffc9d3c844e597e26b27b401ab7d5"

    private val templates = Path.of("../modules/programming/src/main/resources/programming/templates")

    private val ready by lazy {
        if (listOf(JAVA, PYTHON).any { run("docker", "image", "inspect", it) != 0 }) check(run("images/build.sh") == 0) { "The build images cannot be built" }
    }

    fun ensure() = ready

    private fun run(vararg command: String): Int {
        val process = ProcessBuilder(*command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        check(process.waitFor(15, TimeUnit.MINUTES)) { "${command.toList()} hangs" }
        return process.exitValue()
    }

    fun output(vararg command: String): String = ProcessBuilder(*command).redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()

    /** Zips files the way the application sends them. */
    fun sources(files: Map<String, ByteArray>): Path = Files.createTempFile("sources", ".zip").also { target ->
        ZipOutputStream(Files.newOutputStream(target)).use { zip ->
            files.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(content)
                zip.closeEntry()
            }
        }
    }

    /** The phases of a language template, from the same file that the application reads. */
    fun phases(id: String): List<BuildProtocol.Phase> {
        val content: Map<String, Any> = Files.newInputStream(templates.resolve("$id/template.yaml")).use { Yaml().load(it) }
        return jacksonMapperBuilder().build().convertValue(content.getValue("phases"), Array<BuildProtocol.Phase>::class.java).toList()
    }

    /** The files of a language template as they arrive in a build. */
    fun template(id: String, submission: String): Map<String, ByteArray> {
        val directory = templates.resolve(id)
        fun tree(name: String, prefix: String) = Files.walk(directory.resolve(name)).use { files -> files.filter { it.isRegularFile() }.toList() }
            .associate { prefix + it.relativeTo(directory.resolve(name)).toString().replace("dot_", ".") to it.readBytes() }
        return tree("tests", "") + tree(submission, "assignment/")
    }
}
