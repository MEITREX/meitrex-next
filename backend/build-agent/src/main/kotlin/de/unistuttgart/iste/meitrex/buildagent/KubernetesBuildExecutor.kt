package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import io.fabric8.kubernetes.api.model.Container
import io.fabric8.kubernetes.api.model.ContainerBuilder
import io.fabric8.kubernetes.api.model.LocalObjectReference
import io.fabric8.kubernetes.api.model.Pod
import io.fabric8.kubernetes.api.model.PodBuilder
import io.fabric8.kubernetes.api.model.PodSpec
import io.fabric8.kubernetes.api.model.PodSpecBuilder
import io.fabric8.kubernetes.api.model.Quantity
import io.fabric8.kubernetes.api.model.batch.v1.Job
import io.fabric8.kubernetes.api.model.batch.v1.JobBuilder
import io.fabric8.kubernetes.client.KubernetesClient
import io.fabric8.kubernetes.client.KubernetesClientBuilder
import io.fabric8.kubernetes.client.KubernetesClientTimeoutException
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.io.OutputStream
import java.net.InetAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.InstantSource
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** "none" or "egress": the NetworkPolicies of the deployment select pods by it. */
const val NETWORK_LABEL = "de.unistuttgart.iste.meitrex.network"

private const val BUILDER = "builder"
private const val HELPER = "helper"

/** How the kubelet explains that a pod wrote too much, as opposed to a node that has no space left. */
private val STORAGE_EXCEEDED = Regex("emptydir|ephemeral local storage|local ephemeral storage", RegexOption.IGNORE_CASE)

/** The network is probed again this long after the last check, so a later change to the cluster does not go unnoticed. */
private val PROBE_INTERVAL = Duration.ofHours(1)

/** Ends with 42 if one of [targets] answers, with 0 if none does, and with 7 if it cannot tell because nc is missing. */
internal fun probeScript(targets: List<Pair<String, Int>>) =
    "command -v nc >/dev/null 2>&1 || exit 7; sleep 5; " + // policies can take a moment to reach a new pod
        targets.joinToString("") { (host, port) -> "nc -w 3 $host $port </dev/null && exit 42; " } + "exit 0"

@Configuration
@ConditionalOnProperty("meitrex.agent.executor", havingValue = "kubernetes")
class KubernetesConfiguration {
    @Bean
    fun kubernetesBuildExecutor(properties: AgentProperties) = KubernetesBuildExecutor(properties, KubernetesClientBuilder().build())
}

/**
 * Runs every build as a Kubernetes Job of its own. A second container in the pod receives the files, because the build itself
 * must not be able to write them. Splitting a build pod like this follows Artemis, https://github.com/ls1intum/Artemis.
 */
class KubernetesBuildExecutor(
    private val properties: AgentProperties,
    private val client: KubernetesClient,
    private val clock: InstantSource = InstantSource.system(),
) : BuildExecutor, AutoCloseable {
    private val settings = properties.kubernetes
    private val active: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** When the network was last found closed. A policy or a network plugin can be changed after the agent started. */
    @Volatile
    private var probedAt: Instant? = null

    override fun problem(): String? {
        runCatching { client.batch().v1().jobs().inNamespace(settings.namespace).withLabel(AGENT_LABEL, label(properties.name)).list() }
            .exceptionOrNull()?.let { return "The namespace ${settings.namespace} cannot be used: ${it.message}" }
        if (settings.networkProbe && probedAt.let { it == null || clock.instant() >= it + PROBE_INTERVAL }) {
            probeNetwork()?.let { return it }
            probedAt = clock.instant()
        }
        return null
    }

    /** Many clusters accept a NetworkPolicy and do nothing. So a pod like that of a build tries to reach the application and the cluster. */
    private fun probeNetwork(): String? {
        val core = URI(properties.coreUrl)
        val targets = buildList {
            add(InetAddress.getByName(core.host).hostAddress to (if (core.port > 0) core.port else if (core.scheme == "https") 443 else 80))
            System.getenv("KUBERNETES_SERVICE_HOST")?.let { add(it to 443) }
        }
        val name = "meitrex-probe-${UUID.randomUUID().toString().take(8)}"
        val probe = isolated(HELPER, settings.helperImage, listOf("sh", "-c", probeScript(targets)), "50m", 32, emptyMap())
        val pod = client.pods().inNamespace(settings.namespace)
        try {
            val labels = mapOf(AGENT_LABEL to label(properties.name), JOB_LABEL to name, NETWORK_LABEL to "none")
            active += name
            pod.resource(
                PodBuilder().withNewMetadata().withName(name).withLabels<String, String>(labels).endMetadata()
                    .withSpec(podSpec(listOf(probe), workspaceMb = null)).build(),
            ).create()
            val ended = pod.withName(name).waitUntilCondition({ it?.status?.phase in setOf("Succeeded", "Failed") }, 120, TimeUnit.SECONDS)
            val exitCode = ended.status.containerStatuses.firstOrNull()?.state?.terminated?.exitCode
            return when (exitCode) {
                0 -> null
                42 -> "Builds can reach the network. The cluster needs a network plugin that enforces NetworkPolicies, and a policy that denies all traffic in ${settings.namespace}."
                7 -> "The network probe did not work: the image ${settings.helperImage} has no nc."
                else -> "The network probe did not work (exit code $exitCode)."
            }
        } catch (_: KubernetesClientTimeoutException) {
            return "The pod of the network probe did not finish."
        } finally {
            active -= name
            runCatching { pod.withName(name).withGracePeriod(0).delete() }
        }
    }

    override fun open(job: BuildProtocol.Job, input: Path): Sandbox {
        val resource = jobFor(job)
        val name = resource.metadata.name
        active += job.jobId.toString()
        try {
            client.batch().v1().jobs().inNamespace(settings.namespace).resource(resource).create()
            val pod = awaitPod(name, job.image)
            upload(pod, input)
            return KubernetesSandbox(job.jobId.toString(), name, pod)
        } catch (e: Exception) {
            remove(job.jobId.toString(), name)
            throw e
        }
    }

    internal fun jobFor(job: BuildProtocol.Job): Job {
        val lifetime = job.timeoutSeconds + 120L
        val labels = mapOf(
            AGENT_LABEL to label(properties.name),
            JOB_LABEL to job.jobId.toString(),
            NETWORK_LABEL to job.network.name.lowercase(),
        )
        val builder = isolated(
            BUILDER, job.image, waitCommand(lifetime), "${job.cpuMillis}m", job.memoryMb, mapOf("workspace" to "/workspace", "tmp" to "/tmp"),
            // the volumes of the pod count as well; the rest is for the output of the container
            diskMb = volumes(properties.workspaceMb).values.sum() + 100,
        ).edit()
            .addNewEnv().withName("HOME").withValue("/workspace/.home").endEnv()
            .addNewVolumeMount().withName("input").withMountPath("/input").withReadOnly(true).endVolumeMount()
            .withWorkingDir("/workspace").build()
        val helper = isolated(HELPER, settings.helperImage, waitCommand(lifetime), "100m", 64, mapOf("input" to "/input"))
        return JobBuilder().withNewMetadata().withName("meitrex-build-${job.jobId}").withLabels<String, String>(labels).endMetadata()
            .withNewSpec()
            .withBackoffLimit(0)
            .withActiveDeadlineSeconds(lifetime + properties.pullTimeoutSeconds)
            .withTtlSecondsAfterFinished(300)
            .withNewTemplate().withNewMetadata().withLabels<String, String>(labels).endMetadata()
            .withSpec(podSpec(listOf(builder, helper), properties.workspaceMb)).endTemplate()
            .endSpec().build()
    }

    /** Sizes in MiB. */
    private fun volumes(workspaceMb: Int) = mapOf("input" to 1024, "workspace" to workspaceMb, "tmp" to 256)

    /** Meets the Pod Security level "restricted". */
    private fun podSpec(containers: List<Container>, workspaceMb: Int?): PodSpec {
        val spec = PodSpecBuilder()
            .withRestartPolicy("Never")
            .withAutomountServiceAccountToken(false)
            .withEnableServiceLinks(false)
            .withRuntimeClassName(settings.runtimeClassName)
            .withNodeSelector<String, String>(settings.nodeSelector)
            .withImagePullSecrets(settings.imagePullSecrets.map { LocalObjectReference(it) })
            .withNewSecurityContext().withRunAsNonRoot(true).withRunAsUser(BUILD_USER).withRunAsGroup(BUILD_USER).withFsGroup(BUILD_USER)
            .withNewSeccompProfile().withType("RuntimeDefault").endSeccompProfile().endSecurityContext()
            .withContainers(containers)
        if (workspaceMb != null) {
            volumes(workspaceMb).forEach { (volume, size) ->
                spec.addNewVolume().withName(volume).withNewEmptyDir().withSizeLimit(Quantity("${size}Mi")).endEmptyDir().endVolume()
            }
        }
        return spec.build()
    }

    private fun isolated(name: String, image: String, command: List<String>, cpu: String, memoryMb: Int, volumes: Map<String, String>, diskMb: Int = 50): Container {
        val resources = mapOf("cpu" to Quantity(cpu), "memory" to Quantity("${memoryMb}Mi"), "ephemeral-storage" to Quantity("${diskMb}Mi"))
        val container = ContainerBuilder().withName(name).withImage(image).withCommand(command)
            .withNewSecurityContext().withAllowPrivilegeEscalation(false).withPrivileged(false).withReadOnlyRootFilesystem(true)
            .withNewCapabilities().withDrop("ALL").endCapabilities().endSecurityContext()
            .withNewResources().withRequests<String, Quantity>(resources).withLimits<String, Quantity>(resources).endResources()
        volumes.forEach { (volume, path) -> container.addNewVolumeMount().withName(volume).withMountPath(path).endVolumeMount() }
        return container.build()
    }

    private fun awaitPod(jobName: String, image: String): String {
        val pods = client.pods().inNamespace(settings.namespace).withLabel("job-name", jobName)
        // Kubernetes repeats a pull that failed, so only a final problem ends the wait
        val pod = try {
            pods.waitUntilCondition(
                { it != null && (it.isRunning || it.imageProblem?.let(::isFinalPullProblem) == true || it.status?.phase == "Failed") },
                properties.pullTimeoutSeconds, TimeUnit.SECONDS,
            )
        } catch (e: KubernetesClientTimeoutException) {
            val problem = pods.list().items.firstNotNullOfOrNull { it.imageProblem } ?: throw e
            throw IllegalStateException("The image $image could not be pulled: $problem", e)
        }
        pod.imageProblem?.let { throw UnusableImageException("The image $image cannot be used: $it") }
        check(pod.isRunning) { "The pod of the build did not start: ${pod.status?.reason ?: pod.status?.phase}" }
        return pod.metadata.name
    }

    private val Pod.isRunning get() = status?.containerStatuses.orEmpty().let { all -> all.size == 2 && all.all { it.state?.running != null } }

    private val Pod.imageProblem: String?
        get() = status?.containerStatuses.orEmpty().firstOrNull { it.name == BUILDER }?.state?.waiting?.let { waiting ->
            when (waiting.reason) {
                "ErrImagePull", "ImagePullBackOff" -> "${waiting.reason}: ${waiting.message.orEmpty()}"
                "InvalidImageName", "ErrImageNeverPull" -> "${waiting.reason}: the image does not exist"
                else -> null
            }
        }

    private fun upload(pod: String, input: Path) {
        val errors = LimitedOutput(2000)
        val exitCode = Files.newInputStream(input).use { content ->
            client.pods().inNamespace(settings.namespace).withName(pod).inContainer(HELPER)
                .readingInput(content).writingOutput(OutputStream.nullOutputStream()).writingError(errors)
                // the size tells the end, because the connection does not
                .exec("sh", "-c", "head -c ${Files.size(input)} | tar -xf - -C /input").use { it.exitCode().get(120, TimeUnit.SECONDS) }
        }
        check(exitCode == 0) { "The files could not be copied into the pod: ${errors.text()}" }
    }

    private fun remove(jobId: String, jobName: String) {
        client.batch().v1().jobs().inNamespace(settings.namespace).withName(jobName).withGracePeriod(0).delete()
        active -= jobId
    }

    override fun cleanUpOrphans() {
        val mine = label(properties.name)
        client.batch().v1().jobs().inNamespace(settings.namespace).withLabel(AGENT_LABEL, mine).list().items
            .filter { it.metadata.labels[JOB_LABEL] !in active }
            .forEach { client.batch().v1().jobs().inNamespace(settings.namespace).withName(it.metadata.name).delete() }
    }

    override fun close() = client.close()

    /** Values of labels are short and have few characters. */
    private fun label(value: String) = value.replace(Regex("[^A-Za-z0-9_.-]"), "-").takeLast(63).trim('-', '_', '.')

    private inner class KubernetesSandbox(private val jobId: String, private val jobName: String, private val pod: String) : Sandbox {
        private val closed = AtomicBoolean()

        override fun exec(command: List<String>, output: OutputStream, errors: OutputStream, timeout: Duration): Int? = try {
            client.pods().inNamespace(settings.namespace).withName(pod).inContainer(BUILDER).writingOutput(output).writingError(errors)
                .exec(*command.toTypedArray()).use { it.exitCode().get(timeout.toMillis(), TimeUnit.MILLISECONDS) ?: -1 }
        } catch (_: TimeoutException) {
            null
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            throw if (endedByBuild()) SandboxEndedException() else e
        }

        /** The waiting process is gone, or the build wrote more than its volumes may hold. */
        private fun endedByBuild(): Boolean {
            val status = runCatching { client.pods().inNamespace(settings.namespace).withName(pod).get() }.getOrNull()?.status ?: return false
            return status.containerStatuses.orEmpty().any { it.name == BUILDER && it.state?.terminated != null } ||
                STORAGE_EXCEEDED.containsMatchIn(status.message.orEmpty())
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) remove(jobId, jobName)
        }
    }
}
