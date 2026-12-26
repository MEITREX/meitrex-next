package de.unistuttgart.iste.meitrex.buildagent

import com.sun.net.httpserver.HttpServer
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Against the real Docker, with images of its own from a registry of its own. No other image on this computer is touched. */
class DockerImageRetentionTest {
    private val properties = AgentProperties(name = "test-${UUID.randomUUID()}", imageRetentionHours = 24)
    private var now = Instant.parse("2030-01-01T00:00:00Z")
    private val registry = TinyRegistry()
    private val images = mutableSetOf<String>()
    private val containers = mutableSetOf<String>()

    private fun <T> agent(action: (DockerBuildExecutor) -> T): T = DockerBuildExecutor(properties) { now }.use(action)

    private fun image(name: String) = registry.publish(name).also(images::add)

    private fun docker(vararg arguments: String) = DockerImages.output("docker", *arguments)

    private fun exists(image: String) = "sha256:" in docker("image", "inspect", "--format", "{{.Id}}", image)

    private fun markers() = docker("volume", "ls", "-q", "--filter", "label=de.unistuttgart.iste.meitrex.pulled-by=${properties.name}").lines().filter { it.isNotBlank() }

    /** Runs nothing: opening the sandbox is what pulls and uses the image. */
    private fun DockerBuildExecutor.build(image: String) {
        val job = BuildProtocol.Job(UUID.randomUUID(), "lease", image, listOf(BuildProtocol.Phase("test", "true")), BuildProtocol.Network.NONE, 60, 500, 64)
        val input = Files.createTempFile("empty", ".tar").also { file -> TarArchiveOutputStream(Files.newOutputStream(file)).use { it.finish() } }
        try {
            open(job, input).close()
        } finally {
            Files.delete(input)
        }
    }

    @AfterEach
    fun `remove only what this test made`() {
        registry.close()
        containers.forEach { docker("rm", "-f", it) }
        images.forEach { docker("image", "rm", it) }
        markers().forEach { docker("volume", "rm", it) }
        assertThat(images.filter(::exists)).isEmpty()
    }

    @Test
    fun `an image the agent pulled goes when no build has used it for long enough`(): Unit = agent { agent ->
        val (used, unused) = image("used") to image("unused")
        listOf(used, unused).forEach { agent.build(it) }
        now += Duration.ofHours(23)
        agent.build(used)
        agent.cleanUpOrphans()
        assertThat(listOf(used, unused)).allMatch(::exists)
        now += Duration.ofHours(2)
        agent.cleanUpOrphans()
        assertThat(exists(unused)).isFalse()
        assertThat(exists(used)).isTrue()
        assertThat(markers()).hasSize(1)
        agent.build(unused) // is pulled again
        assertThat(exists(unused)).isTrue()
    }

    @Test
    fun `an image that was there before stays`(): Unit = agent { agent ->
        val image = image("before")
        docker("pull", image)
        agent.build(image)
        now += Duration.ofDays(30)
        agent.cleanUpOrphans()
        assertThat(exists(image)).isTrue()
    }

    @Test
    fun `an image that somebody has replaced since stays`(): Unit = agent { agent ->
        val image = image("replaced")
        agent.build(image)
        docker("image", "rm", image)
        registry.publish("replaced")
        docker("pull", image)
        now += Duration.ofDays(30)
        agent.cleanUpOrphans()
        assertThat(exists(image)).isTrue()
        assertThat(markers()).isEmpty()
    }

    @Test
    fun `an image that a running container uses stays until that has ended`(): Unit = agent { agent ->
        val image = image("running")
        agent.build(image)
        val container = docker("run", "-d", "--network", "none", image, "sleep", "600").also(containers::add)
        now += Duration.ofDays(30)
        agent.cleanUpOrphans()
        assertThat(docker("inspect", "--format", "{{.State.Running}}", container)).isEqualTo("true")
        assertThat(exists(image)).isTrue()
        docker("rm", "-f", container)
        agent.cleanUpOrphans()
        assertThat(exists(image)).isFalse()
    }

    @Test
    fun `after a restart the agent still knows which images it pulled`() {
        val (pulled, before) = image("pulled") to image("before")
        docker("pull", before)
        agent { agent -> listOf(pulled, before).forEach { agent.build(it) } }
        now += Duration.ofDays(30)
        agent { restarted ->
            restarted.cleanUpOrphans()
            assertThat(exists(pulled)).describedAs("the time starts again with the restart").isTrue()
            now += Duration.ofHours(25)
            restarted.cleanUpOrphans()
            assertThat(exists(pulled)).isFalse()
            assertThat(exists(before)).isTrue()
            assertThat(markers()).isEmpty()
        }
    }
}

/** Just enough of a registry for `docker pull`: images with the files of busybox, each with a digest of its own. */
private class TinyRegistry : AutoCloseable {
    private val content = ConcurrentHashMap<String, Pair<String, ByteArray>>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/v2/") { exchange ->
            val path = exchange.requestURI.path
            val (type, body) = if (path == "/v2/") "application/json" to "{}".toByteArray() else content[path.substringAfterLast('/')] ?: ("text/plain" to ByteArray(0))
            exchange.responseHeaders["Content-Type"] = type
            exchange.responseHeaders["Docker-Content-Digest"] = digest(body)
            val status = if (body.isEmpty()) 404 else 200
            if (exchange.requestMethod == "HEAD") {
                exchange.responseHeaders["Content-Length"] = body.size.toString()
                exchange.sendResponseHeaders(status, -1)
            } else {
                exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                exchange.responseBody.write(body)
            }
            exchange.close()
        }
        start()
    }

    private fun digest(bytes: ByteArray) = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun add(type: String, bytes: ByteArray) = digest(bytes).also { content[it] = type to bytes }

    /** Every call makes another image. The tag is the name, so that all images can be told apart by their last path part. */
    fun publish(name: String): String {
        val layerDigest = add("application/octet-stream", layer)
        val architecture = DockerImages.output("docker", "version", "--format", "{{.Server.Arch}}")
        val config = """{"architecture":"$architecture","os":"linux","config":{"Env":["PATH=/bin"],"Labels":{"id":"${UUID.randomUUID()}"}},"rootfs":{"type":"layers","diff_ids":["$layerDigest"]}}""".toByteArray()
        val configType = "application/vnd.oci.image.config.v1+json"
        val manifestType = "application/vnd.oci.image.manifest.v1+json"
        val manifest = """{"schemaVersion":2,"mediaType":"$manifestType","config":{"mediaType":"$configType","digest":"${add(configType, config)}","size":${config.size}},
            "layers":[{"mediaType":"application/vnd.oci.image.layer.v1.tar","digest":"$layerDigest","size":${layer.size}}]}""".toByteArray()
        add(manifestType, manifest)
        content[name] = manifestType to manifest
        return "127.0.0.1:${server.address.port}/retention:$name"
    }

    override fun close() = server.stop(0)

    companion object {
        /** The files of the busybox image that all of these tests use anyway. */
        private val layer: ByteArray by lazy {
            val container = DockerImages.output("docker", "create", "--quiet", DockerImages.SHELL).lines().last()
            val files = Files.createTempFile("busybox", ".tar")
            try {
                DockerImages.output("docker", "export", "--output", files.toString(), container)
                Files.readAllBytes(files)
            } finally {
                DockerImages.output("docker", "rm", container)
                Files.delete(files)
            }
        }
    }
}
