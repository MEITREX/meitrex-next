package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import io.fabric8.kubernetes.api.model.PodBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import io.fabric8.kubernetes.client.http.BasicBuilder
import io.fabric8.kubernetes.client.http.HttpRequest
import io.fabric8.kubernetes.client.http.Interceptor
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient
import org.assertj.core.api.AbstractThrowableAssert
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.function.Consumer
import kotlin.io.path.writeText

/** Against a mock of the API server: it stores objects but runs no pods, so exec and real isolation are not covered. */
@EnableKubernetesMockClient(crud = true, kubernetesClientBuilderCustomizer = OneRequestPerConnection::class)
class KubernetesBuildExecutorTest {
    lateinit var client: KubernetesClient

    private val properties = AgentProperties(
        name = "agent_1", coreUrl = "http://127.0.0.1:8080", pullTimeoutSeconds = 5,
        kubernetes = AgentProperties.Kubernetes(namespace = "builds", networkProbe = false, runtimeClassName = "gvisor", imagePullSecrets = listOf("registry")),
    )
    private val job = BuildProtocol.Job(
        UUID.randomUUID(), "lease", "example.org/image:1", listOf(BuildProtocol.Phase("test", "true")), BuildProtocol.Network.NONE, 60, 1500, 512,
    )

    @Test
    fun `the pod of a build meets the restricted level and cannot change its input`() {
        val resource = KubernetesBuildExecutor(properties, client).jobFor(job)
        with(resource.spec) {
            assertThat(backoffLimit).isZero()
            assertThat(activeDeadlineSeconds).isEqualTo(185)
            assertThat(ttlSecondsAfterFinished).isEqualTo(300)
        }
        assertThat(resource.spec.template.metadata.labels).containsEntry(NETWORK_LABEL, "none").containsEntry(AGENT_LABEL, "agent_1")
        val pod = resource.spec.template.spec
        assertThat(pod.automountServiceAccountToken).isFalse()
        assertThat(pod.enableServiceLinks).isFalse()
        assertThat(pod.restartPolicy).isEqualTo("Never")
        assertThat(pod.runtimeClassName).isEqualTo("gvisor")
        assertThat(pod.imagePullSecrets.map { it.name }).containsExactly("registry")
        assertThat(pod.securityContext.runAsNonRoot).isTrue()
        assertThat(pod.securityContext.runAsUser).isEqualTo(BUILD_USER)
        assertThat(pod.securityContext.seccompProfile.type).isEqualTo("RuntimeDefault")
        assertThat(pod.volumes).allSatisfy { assertThat(it.emptyDir.sizeLimit).isNotNull() }
        assertThat(pod.containers.map { it.name }).containsExactly("builder", "helper")
        assertThat(pod.containers).allSatisfy {
            assertThat(it.securityContext.allowPrivilegeEscalation).isFalse()
            assertThat(it.securityContext.readOnlyRootFilesystem).isTrue()
            assertThat(it.securityContext.capabilities.drop).containsExactly("ALL")
            assertThat(it.resources.limits).isEqualTo(it.resources.requests).containsKeys("cpu", "memory", "ephemeral-storage")
        }
        val builder = pod.containers.first()
        assertThat(builder.volumeMounts.single { it.mountPath == "/input" }.readOnly).isTrue()
        assertThat(builder.resources.limits.getValue("cpu").toString()).isEqualTo("1500m")
    }

    @Test
    fun `an image that does not exist fails the build, a registry that does not answer only this attempt`() {
        pull("Back-off pulling image: ErrImagePull: manifest unknown").isInstanceOf(UnusableImageException::class.java).hasMessageContaining("manifest unknown")
        client.pods().inNamespace("builds").delete()
        pull("Back-off pulling image: ErrImagePull: 503 Service Unavailable").isNotInstanceOf(UnusableImageException::class.java).hasMessageContaining("503")
    }

    private fun pull(message: String): AbstractThrowableAssert<*, *> {
        val executor = KubernetesBuildExecutor(properties, client)
        val job = job.copy(jobId = UUID.randomUUID())
        val name = "meitrex-build-${job.jobId}"
        CompletableFuture.runAsync {
            while (client.batch().v1().jobs().inNamespace("builds").withName(name).get() == null) Thread.sleep(20)
            client.pods().inNamespace("builds").resource(
                PodBuilder().withNewMetadata().withName("$name-x").addToLabels("job-name", name).endMetadata()
                    .withNewStatus().withPhase("Pending")
                    .addNewContainerStatus().withName("builder").withNewState().withNewWaiting().withReason("ImagePullBackOff").withMessage(message).endWaiting().endState().endContainerStatus()
                    .endStatus().build(),
            ).create()
        }
        val input = Files.createTempFile("input", ".tar")
        return assertThatThrownBy { executor.open(job, input) }.also {
            assertThat(client.batch().v1().jobs().inNamespace("builds").list().items).isEmpty()
        }
    }

    @Test
    fun `only leftovers of this agent are removed`() {
        val mine = KubernetesBuildExecutor(properties, client)
        val other = KubernetesBuildExecutor(properties.copy(name = "agent_2"), client)
        for ((executor, id) in listOf(mine to UUID.randomUUID(), other to UUID.randomUUID())) {
            client.batch().v1().jobs().inNamespace("builds").resource(executor.jobFor(job.copy(jobId = id))).create()
        }
        mine.cleanUpOrphans()
        assertThat(client.batch().v1().jobs().inNamespace("builds").list().items.map { it.metadata.labels[AGENT_LABEL] }).containsExactly("agent_2")
    }

    @Test
    fun `a probe that gets through or cannot tell stops the agent, and it is repeated every hour`() {
        var now = Instant.parse("2030-01-01T00:00:00Z")
        val executor = KubernetesBuildExecutor(properties.copy(kubernetes = properties.kubernetes.copy(networkProbe = true)), client) { now }
        fun answerProbe(exitCode: Int) = CompletableFuture.runAsync {
            val pods = client.pods().inNamespace("builds")
            while (pods.list().items.isEmpty()) Thread.sleep(20)
            pods.withName(pods.list().items.single().metadata.name).editStatus { pod ->
                PodBuilder(pod).withNewStatus().withPhase("Failed")
                    .addNewContainerStatus().withName("helper").withNewState().withNewTerminated().withExitCode(exitCode).endTerminated().endState().endContainerStatus()
                    .endStatus().build()
            }
        }
        answerProbe(42)
        assertThat(executor.problem()).contains("Builds can reach the network")
        answerProbe(7)
        assertThat(executor.problem()).contains("has no nc")
        answerProbe(0)
        assertThat(executor.problem()).isNull()

        now += Duration.ofMinutes(59)
        assertThat(executor.problem()).describedAs("no new probe, which nobody would answer").isNull()
        now += Duration.ofMinutes(1)
        answerProbe(42)
        assertThat(executor.problem()).describedAs("the policy was removed meanwhile").contains("Builds can reach the network")
        answerProbe(0)
        assertThat(executor.problem()).isNull()
        assertThat(client.pods().inNamespace("builds").list().items).isEmpty()
    }

    @Test
    fun `the script of the probe fails without nc`(@TempDir commands: Path) {
        fun command(name: String, script: String) =
            commands.resolve(name).also { it.writeText("#!/bin/sh\n$script\n") }.toFile().setExecutable(true)
        fun probe() = ProcessBuilder("/bin/sh", "-c", probeScript(listOf("10.0.0.1" to 443, "10.0.0.2" to 80)))
            .apply { environment()["PATH"] = commands.toString() }.start().waitFor()
        command("sleep", "exit 0")
        assertThat(probe()).describedAs("no nc").isEqualTo(7)
        command("nc", "exit 1")
        assertThat(probe()).describedAs("nothing answers").isZero()
        command("nc", "[ \"\$3\" = 10.0.0.2 ]")
        assertThat(probe()).describedAs("the second one answers").isEqualTo(42)
    }
}

/** On a busy machine, the mock sometimes never gets a request on a connection that was used before, and the client waits until it times out. */
class OneRequestPerConnection : Consumer<KubernetesClientBuilder> {
    private val close = object : Interceptor {
        override fun before(headers: BasicBuilder, request: HttpRequest, tags: Interceptor.RequestTags) {
            // a watch is a WebSocket, which needs this header for itself
            if ("watch=true" !in request.uri().query.orEmpty()) headers.setHeader("Connection", "close")
        }
    }

    override fun accept(builder: KubernetesClientBuilder) {
        builder.withHttpClientBuilderConsumer { it.addOrReplaceInterceptor("one-request-per-connection", close) }
    }
}
