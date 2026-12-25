package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol.Outcome
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol.TestOutcome
import com.sun.net.httpserver.HttpServer
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteIfExists

/** Real builds in real containers, of friendly and of hostile code. */
class DockerBuildTest {
    companion object {
        private val properties = AgentProperties(name = "test-${UUID.randomUUID()}", workspaceMb = 256, pidsLimit = 200)
        private val executor = DockerBuildExecutor(properties)

        @JvmStatic
        @BeforeAll
        fun prepare() = DockerImages.ensure()

        @JvmStatic
        @AfterAll
        fun close() {
            executor.close()
            properties.temporaryFiles.toFile().deleteRecursively()
        }
    }

    private val phases = listOf("java-gradle", "java-maven", "python-pytest", "generic").associateWith(DockerImages::phases)

    private fun job(language: String, seconds: Int = 90, memoryMb: Int = 1536, network: BuildProtocol.Network = BuildProtocol.Network.NONE) = BuildProtocol.Job(
        UUID.randomUUID(), "lease",
        when (language) {
            "python-pytest" -> DockerImages.PYTHON
            "generic" -> DockerImages.SHELL
            else -> DockerImages.JAVA
        },
        phases.getValue(language), network, seconds, 2000, memoryMb,
    )

    private fun build(job: BuildProtocol.Job, files: Map<String, ByteArray>): BuildProtocol.Result {
        val sources = DockerImages.sources(files)
        try {
            return BuildRunner(executor, properties).run(job, sources, onPhase = {}, onSandbox = {})
        } finally {
            sources.deleteIfExists()
        }
    }

    private fun python(submission: String, tests: String? = null, seconds: Int = 60): BuildProtocol.Result = build(
        job("python-pytest", seconds, memoryMb = 256),
        DockerImages.template("python-pytest", "solution") + ("assignment/src/binary_search.py" to submission.trimIndent().toByteArray()) +
            (tests?.let { mapOf("tests/test_binary_search.py" to it.trimIndent().toByteArray()) } ?: emptyMap()),
    )

    private fun shell(program: String) =
        build(job("generic", 30, 64), DockerImages.template("generic", "solution") + ("assignment/program.sh" to program.trimIndent().toByteArray()))

    private val BuildProtocol.Result.outcomes get() = tests.associate { it.name to it.outcome }

    @AfterEach
    fun `nothing is left behind`() {
        val label = "label=$AGENT_LABEL=${properties.name}"
        assertThat(DockerImages.output("docker", "ps", "-aq", "--filter", label)).isEmpty()
        assertThat(DockerImages.output("docker", "volume", "ls", "-q", "--filter", label)).isEmpty()
        assertThat(properties.temporaryFiles.toFile().list().orEmpty()).isEmpty()
    }

    // --- friendly ---

    @Test
    fun `solutions pass and templates fail in every language`() {
        for (language in phases.keys) {
            val solution = build(job(language), DockerImages.template(language, "solution"))
            assertThat(solution.outcome).describedAs("$language ${solution.phases}").isEqualTo(Outcome.SUCCEEDED)
            assertThat(solution.outcomes.values).describedAs(language).isNotEmpty().containsOnly(TestOutcome.PASSED)
            val template = build(job(language), DockerImages.template(language, "template"))
            assertThat(template.outcome).describedAs(language).isEqualTo(Outcome.SUCCEEDED)
            assertThat(template.outcomes.values).describedAs(language).contains(TestOutcome.FAILED)
            assertThat(template.outcomes.keys).isEqualTo(solution.outcomes.keys)
        }
    }

    @Test
    fun `a compiler error is a failed build with the compiler's words`() {
        val result = build(job("java-gradle"), DockerImages.template("java-gradle", "solution") + ("assignment/src/exercise/BinarySearch.java" to "class {".toByteArray()))
        assertThat(result.outcome).isEqualTo(Outcome.BUILD_FAILED)
        assertThat(result.phases.single().log).contains("BinarySearch.java:1: error")
    }

    // --- hostile ---

    @Test
    fun `an endless loop costs one test in Java`() {
        val source = "package exercise; public class BinarySearch { public static int indexOf(int[] a, int v) { while (a.length == 0) { } return -1; } }"
        val result = build(job("java-gradle"), DockerImages.template("java-gradle", "solution") + ("assignment/src/exercise/BinarySearch.java" to source.toByteArray()))
        assertThat(result.outcomes).isEqualTo(
            mapOf("BinarySearchTest.findsValues()" to TestOutcome.FAILED, "BinarySearchTest.reportsMissingValues()" to TestOutcome.PASSED, "BinarySearchTest.acceptsEmptyArray()" to TestOutcome.FAILED),
        )
    }

    @Test
    fun `an endless loop outside of the tests is stopped`() {
        val start = System.nanoTime()
        val result = python("while True: pass", seconds = 5)
        assertThat(result.outcome).isEqualTo(Outcome.TIMED_OUT)
        assertThat(result.phases.last().exitCode).isNull()
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(25))
    }

    @Test
    fun `a fork bomb stays in its container`() {
        val result = python(
            """
            import os
            while True:
                try:
                    os.fork()
                except OSError:
                    pass
            """,
            seconds = 8,
        )
        assertThat(result.outcome).isIn(Outcome.BUILD_FAILED, Outcome.TIMED_OUT)
        assertThat(result.tests).isEmpty()
    }

    @Test
    fun `memory, disk and output are limited`() {
        val result = python(
            """
            import os, sys
            def index_of(what, _):
                if what == "memory":
                    return len(bytearray(2 * 1024 ** 3))
                if what == "disk":
                    try:
                        with open("/workspace/big", "wb") as file:
                            for _ in range(1024):
                                file.write(b"x" * 1024 ** 2)
                    finally:
                        os.remove("/workspace/big")
                for _ in range(200_000):
                    sys.__stderr__.write("spam " * 20)
                return 0
            """,
            """
            import pytest
            from binary_search import index_of
            def test_disk():
                with pytest.raises(OSError):
                    index_of("disk", 0)
            def test_output(capfd):
                with capfd.disabled():
                    assert index_of("output", 0) == 0
            """,
        )
        assertThat(result.phases.last().log.length).isLessThan(1_100_000)
        assertThat(result.phases.last().log).contains("output truncated")
        assertThat(result.outcomes).isEqualTo(mapOf("test_binary_search.test_disk" to TestOutcome.PASSED, "test_binary_search.test_output" to TestOutcome.PASSED))

        val memory = python("x = bytearray(2 * 1024 ** 3)\nfor i in range(0, len(x), 4096): x[i] = 1")
        assertThat(memory.outcomes.values).doesNotContain(TestOutcome.PASSED)
    }

    @Test
    fun `a solution that prints a lot keeps its result`() {
        val noise = """for (int i = 0; i < 30000; i++) System.out.println("looking at position " + i + " of the array " + ".".repeat(80));"""
        val source = """package exercise; public class BinarySearch { public static int indexOf(int[] a, int v) { $noise
            for (int i = 0; i < a.length; i++) if (a[i] == v) return i; return -1; } }"""
        for (language in listOf("java-gradle", "java-maven")) {
            val result = build(job(language), DockerImages.template(language, "solution") + ("assignment/src/exercise/BinarySearch.java" to source.toByteArray()))
            assertThat(result.outcome).describedAs(language).isEqualTo(Outcome.SUCCEEDED)
            assertThat(result.outcomes.values).describedAs(language).hasSize(3).containsOnly(TestOutcome.PASSED)
            assertThat(result.truncated).describedAs(language).isFalse()
        }
    }

    @Test
    fun `what students see of a failed compilation has no line of the tests`() {
        val source = "package exercise; public class BinarySearch { }"
        for (language in listOf("java-gradle", "java-maven")) {
            val result = build(job(language), DockerImages.template(language, "solution") + ("assignment/src/exercise/BinarySearch.java" to source.toByteArray()))
            assertThat(result.outcome).isEqualTo(Outcome.BUILD_FAILED)
            val studentPhases = phases.getValue(language).filter { it.studentLog }.map { it.name }
            assertThat(result.phases.filter { it.name in studentPhases }.joinToString { it.log }).describedAs(language).doesNotContain("BinarySearchTest")
            assertThat(result.phases.last().log).describedAs("staff see it").contains("BinarySearchTest")
        }
    }

    @Test
    fun `nothing can be written to the disk of the host`() {
        val tag = "meitrex-test-volume:${UUID.randomUUID()}"
        val context = Files.createTempDirectory("volume-image")
        Files.writeString(context.resolve("Dockerfile"), "FROM ${DockerImages.SHELL}\nRUN mkdir -p /cache /workspace/deep && chmod 1777 /cache\nVOLUME /cache /workspace/deep\n")
        val volumes = DockerImages.output("docker", "volume", "ls", "-q").lines().toSet()
        try {
            assertThat(DockerImages.output("docker", "build", "-t", tag, context.toString())).contains("tagged")
            val job = job("generic", 30, 64).copy(image = tag)
            val input = Files.createTempFile("empty", ".tar").also { file -> TarArchiveOutputStream(Files.newOutputStream(file)).use { it.finish() } }
            executor.open(job, input).use { sandbox ->
                val container = DockerImages.output("docker", "ps", "-q", "--filter", "label=$JOB_LABEL=${job.jobId}")
                assertThat(DockerImages.output("docker", "inspect", "-f", "{{.HostConfig.LogConfig.Type}}", container)).describedAs("the log lies on the host").isEqualTo("none")
                val output = LimitedOutput(10_000)
                // everything that is writable and not in memory
                sandbox.exec(listOf("sh", "-c", "echo x > /cache/x && echo writable; grep -v -E ' (tmpfs|proc|sysfs|devpts|mqueue|cgroup2?|devtmpfs) ' /proc/mounts | grep ' rw' | cut -d' ' -f2"), output, output, Duration.ofSeconds(10))
                assertThat(output.text().trim().lines().filter { it !in listOf("/etc/resolv.conf", "/etc/hostname", "/etc/hosts") }).containsExactly("writable")
                val size = LimitedOutput(1000)
                sandbox.exec(listOf("sh", "-c", "dd if=/dev/zero of=/cache/big bs=1M count=200 2>/dev/null; du -m /cache/big | cut -f1"), size, size, Duration.ofSeconds(10))
                assertThat(size.text().trim().toInt()).isLessThan(100)
            }
        } finally {
            DockerImages.output("docker", "image", "rm", "-f", tag)
        }
        val left = DockerImages.output("docker", "volume", "ls", "-q", "--filter", "dangling=true").lines().toSet() - volumes
        assertThat(left.filter { DockerImages.output("docker", "volume", "inspect", "-f", "{{.CreatedAt}}", it).isNotEmpty() }).describedAs("anonymous volumes").isEmpty()
    }

    @Test
    fun `code finds nothing to attack`() {
        val result = python(
            "",
            """
            import os, socket, subprocess, pytest

            def test_user_is_not_root():
                assert os.getuid() == 10001 and os.getgid() == 10001 and 0 not in os.getgroups()

            def test_no_capabilities_and_no_new_privileges():
                status = open("/proc/self/status").read()
                assert "CapEff:\t0000000000000000" in status and "CapBnd:\t0000000000000000" in status and "NoNewPrivs:\t1" in status

            def test_no_network():
                assert [name for _, name in socket.if_nameindex() if name != "lo" and open(f"/sys/class/net/{name}/flags").read().strip() != "0x80"] == []
                for address in [("1.1.1.1", 443), ("172.17.0.1", 80), ("169.254.169.254", 80)]:
                    with pytest.raises(OSError):
                        socket.create_connection(address, 2)

            @pytest.mark.parametrize("path", ["/input/work/tests/test_binary_search.py", "/input/run/1.sh", "/etc/passwd", "/usr/x", "/x"])
            def test_cannot_write(path):
                with pytest.raises(OSError):
                    open(path, "a")

            def test_no_docker_socket_and_no_secrets():
                assert not os.path.exists("/var/run/docker.sock")
                assert not [name for name in os.environ if "SECRET" in name.upper() or "TOKEN" in name.upper() or "LEASE" in name.upper()]
            """,
        )
        assertThat(result.tests.filter { it.outcome != TestOutcome.PASSED }).isEmpty()
        assertThat(result.tests).hasSize(9)
    }

    @Test
    fun `forged result files do not help`() {
        val forged = """<testsuite name="tests"><testcase name="greets the world"/></testsuite>"""
        val written = shell("echo Hello\nmkdir results\necho '$forged' > results/forged.xml\nln -s /etc/passwd results/link.xml")
        assertThat(written.outcomes).isEqualTo(mapOf("tests.greets the world" to TestOutcome.FAILED))
        val killed = shell("mkdir results\necho '$forged' > results/forged.xml\nkill -9 \$PPID")
        assertThat(killed.outcome).describedAs(killed.toString()).isEqualTo(Outcome.BUILD_FAILED)
        assertThat(killed.tests).isEmpty()

        val python = python(
            """
            import os
            os.makedirs("results", exist_ok=True)
            open("results/tests.xml", "w").write('<testsuite><testcase classname="tests.test_binary_search" name="test_finds_values"/></testsuite>')
            os._exit(0)
            """,
        )
        assertThat(python.outcomes.values).describedAs(python.toString()).doesNotContain(TestOutcome.PASSED)

        val java = """package exercise; public class BinarySearch { public static int indexOf(int[] a, int v) { Runtime.getRuntime().halt(0); return -1; } }"""
        for (language in listOf("java-gradle", "java-maven")) {
            val result = build(job(language), DockerImages.template(language, "solution") + ("assignment/src/exercise/BinarySearch.java" to java.toByteArray()))
            assertThat(result.outcomes.values).describedAs("$language $result").hasSize(3).containsOnly(TestOutcome.FAILED)
        }
    }

    @Test
    fun `processes that a phase leaves behind are stopped`() {
        val job = job("generic", 30, 64).copy(
            phases = listOf(
                BuildProtocol.Phase("first", "(while true; do echo alive >> late; sleep 0.1; done) & sleep 1"),
                BuildProtocol.Phase(
                    "second", "a=\$(wc -c < late); sleep 1; b=\$(wc -c < late); mkdir results; [ \$a = \$b ] && echo '<testsuite><testcase name=\"quiet\"/></testsuite>' > results/a.xml",
                    listOf("results/*.xml"),
                ),
            ),
        )
        assertThat(build(job, mapOf("x" to ByteArray(0))).outcomes).isEqualTo(mapOf("quiet" to TestOutcome.PASSED))
    }

    // --- operation ---

    @Test
    fun `only an image that does not exist is final, and egress needs consent and a network`() {
        // plays a registry: Docker speaks plain HTTP with addresses of this computer
        val registry = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val path = exchange.requestURI.path
                val status = if (path == "/v2/") 200 else if ("missing" in path) 404 else 503
                val body = if (status == 404) """{"errors":[{"code":"MANIFEST_UNKNOWN","message":"manifest unknown"}]}""" else "{}"
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, if (exchange.requestMethod == "HEAD") -1 else body.length.toLong())
                if (exchange.requestMethod != "HEAD") exchange.responseBody.write(body.toByteArray())
                exchange.close()
            }
            start()
        }
        try {
            fun pull(name: String) = assertThatThrownBy { build(job("generic").copy(image = "127.0.0.1:${registry.address.port}/$name:1"), emptyMap()) }
            pull("missing").isInstanceOf(UnusableImageException::class.java)
            pull("unavailable").isNotInstanceOf(UnusableImageException::class.java)
        } finally {
            registry.stop(0)
        }
        assertThatThrownBy { build(job("generic", network = BuildProtocol.Network.EGRESS), emptyMap()) }.isInstanceOf(UnusableImageException::class.java)
        assertThatThrownBy { DockerBuildExecutor(properties.copy(allowEgress = true)).close() }.hasMessageContaining("egress-network")
    }

    @Test
    fun `closing the sandbox ends a build, and leftovers of a crash are removed`() {
        val sandbox = CompletableFuture<Sandbox>()
        val sources = DockerImages.sources(mapOf("x" to ByteArray(0)))
        val build = CompletableFuture.supplyAsync {
            runCatching { BuildRunner(executor, properties).run(job("generic").copy(phases = listOf(BuildProtocol.Phase("wait", "sleep 60"))), sources, {}, sandbox::complete) }
        }
        sandbox.get(30, TimeUnit.SECONDS).close()
        assertThat(build.get(15, TimeUnit.SECONDS).getOrNull()?.outcome).isNotEqualTo(Outcome.SUCCEEDED)

        val crashed = DockerBuildExecutor(properties)
        val input = Files.createTempFile("empty", ".tar").also { file -> TarArchiveOutputStream(Files.newOutputStream(file)).use { it.finish() } }
        crashed.open(job("generic"), input)
        executor.cleanUpOrphans()
    }
}
