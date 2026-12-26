package de.unistuttgart.iste.meitrex.buildagent

import com.github.dockerjava.api.DockerClient
import com.github.dockerjava.api.async.ResultCallback
import com.github.dockerjava.api.exception.ConflictException
import com.github.dockerjava.api.exception.NotFoundException
import com.github.dockerjava.api.model.AccessMode
import com.github.dockerjava.api.model.Bind
import com.github.dockerjava.api.model.Capability
import com.github.dockerjava.api.model.Frame
import com.github.dockerjava.api.model.HostConfig
import com.github.dockerjava.api.model.LogConfig
import com.github.dockerjava.api.model.StreamType
import com.github.dockerjava.api.model.Volume
import com.github.dockerjava.core.DefaultDockerClientConfig
import com.github.dockerjava.core.DockerClientImpl
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.InstantSource
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val MIB = 1024L * 1024

/** On an empty volume for each image that an agent pulled: the agent's name, the image, and the id it had. */
private const val PULLED_BY_LABEL = "de.unistuttgart.iste.meitrex.pulled-by"
private const val IMAGE_LABEL = "de.unistuttgart.iste.meitrex.image"
private const val IMAGE_ID_LABEL = "de.unistuttgart.iste.meitrex.image-id"

/** Runs builds as containers of the Docker daemon that `DOCKER_HOST` or the local socket leads to. Whoever has that socket controls the host. */
@Component
@ConditionalOnProperty("meitrex.agent.executor", havingValue = "docker", matchIfMissing = true)
class DockerBuildExecutor(private val properties: AgentProperties, private val clock: InstantSource = InstantSource.system()) : BuildExecutor, AutoCloseable {
    init {
        require(!properties.allowEgress || !properties.docker.egressNetwork.isNullOrBlank()) {
            "meitrex.agent.allow-egress needs meitrex.agent.docker.egress-network, a Docker network that does not lead to internal systems"
        }
    }

    private val docker: DockerClient = DefaultDockerClientConfig.createDefaultConfigBuilder().build().let { config ->
        DockerClientImpl.getInstance(
            config,
            // an exec blocks its connection until the phase ends
            ApacheDockerHttpClient.Builder().dockerHost(config.dockerHost).sslConfig(config.sslConfig).maxConnections(10 + 10 * properties.slots)
                .connectionTimeout(Duration.ofSeconds(10)).build(),
        )
    }

    /** Ids of the jobs that have a sandbox now. */
    private val active: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** When a build last used an image. After a restart, the time from which the agent knows of it. */
    private val lastUse = ConcurrentHashMap<String, Instant>()

    override fun problem(): String? = runCatching { docker.pingCmd().exec() }.exceptionOrNull()?.let { "Docker does not answer: ${it.message}" }

    override fun open(job: BuildProtocol.Job, input: Path): Sandbox {
        pull(job.image)
        val jobId = job.jobId.toString()
        val labels = mapOf(AGENT_LABEL to properties.name, JOB_LABEL to jobId)
        active += jobId
        val volume = docker.createVolumeCmd().withLabels(labels).exec().name
        var container: String? = null
        try {
            fill(volume, job, input, labels)
            container = docker.createContainerCmd(job.image)
                .withLabels(labels)
                .withEntrypoint(waitCommand(job.timeoutSeconds + 120L))
                .withCmd(emptyList<String>())
                .withUser("$BUILD_USER:$BUILD_USER")
                .withWorkingDir("/workspace")
                .withEnv("HOME=/workspace/.home")
                .withHostConfig(hostConfig(job, volume, declaredVolumes(job.image)))
                .exec().id
            docker.startContainerCmd(container).exec()
            return DockerSandbox(jobId, container, volume)
        } catch (e: Exception) {
            remove(jobId, container, volume)
            throw e
        }
    }

    /** Directories that the image declares as volumes. Docker would put them on the disk of the host, writable and without a limit. */
    private fun declaredVolumes(image: String): Set<String> =
        docker.inspectImageCmd(image).exec().config?.volumes.orEmpty().keys.map { "/" + it.trim('/') }.toSet() - setOf("/input", "/workspace", "/tmp")

    private fun hostConfig(job: BuildProtocol.Job, volume: String, declaredVolumes: Set<String>): HostConfig {
        // files in the workspace are kept in memory and count towards the limit
        val memory = (job.memoryMb + properties.workspaceMb) * MIB
        return HostConfig.newHostConfig()
            .withAutoRemove(true)
            // a build can write to the output of the container, which Docker would keep on its disk
            .withLogConfig(LogConfig(LogConfig.LoggingType.NONE))
            .withBinds(Bind(volume, Volume("/input"), AccessMode.ro))
            .withReadonlyRootfs(true)
            .withTmpFs(
                declaredVolumes.associateWith { "rw,nosuid,nodev,size=16m,mode=1777" } + mapOf(
                    // exec: Gradle loads native libraries from its home directory
                    "/workspace" to "rw,exec,nosuid,nodev,size=${properties.workspaceMb}m,uid=$BUILD_USER,gid=$BUILD_USER,mode=0700",
                    "/tmp" to "rw,exec,nosuid,nodev,size=256m,mode=1777",
                ),
            )
            .withMemory(memory)
            .withMemorySwap(memory)
            .withNanoCPUs(job.cpuMillis * 1_000_000L)
            .withPidsLimit(properties.pidsLimit)
            .withCapDrop(Capability.ALL)
            .withSecurityOpts(listOf("no-new-privileges"))
            .withNetworkMode(if (job.network == BuildProtocol.Network.EGRESS) properties.docker.egressNetwork else "none")
            .withRuntime(properties.docker.runtime)
    }

    private fun pull(image: String) {
        lastUse[image] = clock.instant() // first, so that it is not removed at this moment
        if (imageId(image) != null) return
        val pull = docker.pullImageCmd(image).start()
        val done = try {
            pull.awaitCompletion(properties.pullTimeoutSeconds, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            pull.close()
            throw e
        } catch (e: Exception) {
            val message = "The image $image cannot be pulled: ${e.message}"
            throw if (e is NotFoundException || isFinalPullProblem(e.message.orEmpty())) UnusableImageException(message) else IllegalStateException(message)
        }
        // stop a pull that ran over its time instead of letting it fill the disk in the background
        if (!done) {
            pull.close()
            throw IllegalStateException("Pulling the image $image took too long")
        }
        // Docker itself remembers which images are the agent's, so a restart or a new container of the agent does not forget it
        imageId(image)?.let { docker.createVolumeCmd().withLabels(mapOf(PULLED_BY_LABEL to properties.name, IMAGE_LABEL to image, IMAGE_ID_LABEL to it)).exec() }
    }

    private fun imageId(image: String): String? = try {
        docker.inspectImageCmd(image).exec().id
    } catch (_: NotFoundException) {
        null
    }

    /** Removes images this agent pulled and has not used within the retention; never one it did not pull itself. */
    private fun pruneImages() {
        if (properties.imageRetentionHours <= 0) return
        val now = clock.instant()
        val cutoff = now - Duration.ofHours(properties.imageRetentionHours)
        for (marker in docker.listVolumesCmd().withFilter("label", listOf("$PULLED_BY_LABEL=${properties.name}")).exec().volumes.orEmpty()) {
            val image = marker.labels[IMAGE_LABEL] ?: continue
            if (lastUse.computeIfAbsent(image) { now } > cutoff) continue
            try {
                // under another id, somebody else has pulled or built it since
                if (imageId(image) == marker.labels[IMAGE_ID_LABEL]) docker.removeImageCmd(image).exec()
            } catch (_: ConflictException) { // a container uses it; next time
                continue
            } catch (_: NotFoundException) {
            }
            docker.removeVolumeCmd(marker.name).exec()
        }
    }

    /** Copies the files through a container that is never started: a volume cannot be written to in another way. */
    private fun fill(volume: String, job: BuildProtocol.Job, input: Path, labels: Map<String, String>) {
        val loader = docker.createContainerCmd(job.image).withLabels(labels).withEntrypoint("true")
            .withHostConfig(HostConfig.newHostConfig().withBinds(Bind(volume, Volume("/input"))).withNetworkMode("none")).exec().id
        try {
            Files.newInputStream(input).use { docker.copyArchiveToContainerCmd(loader).withRemotePath("/input").withTarInputStream(it).exec() }
        } finally {
            docker.removeContainerCmd(loader).withForce(true).withRemoveVolumes(true).exec()
        }
    }

    private fun remove(jobId: String, container: String?, volume: String) {
        active -= jobId
        container?.let { id ->
            try {
                docker.removeContainerCmd(id).withForce(true).withRemoveVolumes(true).exec()
            } catch (_: NotFoundException) {
            } catch (_: ConflictException) { // Docker is removing it already
            }
        }
        // the container may take a moment to go
        repeat(20) {
            try {
                docker.removeVolumeCmd(volume).exec()
                return
            } catch (_: NotFoundException) {
                return
            } catch (_: ConflictException) {
                Thread.sleep(250)
            }
        }
    }

    /** What carries this agent's name but belongs to no running build, for example after a crash. */
    override fun cleanUpOrphans() {
        docker.listContainersCmd().withShowAll(true).withLabelFilter(mapOf(AGENT_LABEL to properties.name)).exec()
            .filter { it.labels[JOB_LABEL] !in active }.forEach { runCatching { docker.removeContainerCmd(it.id).withForce(true).withRemoveVolumes(true).exec() } }
        docker.listVolumesCmd().withFilter("label", listOf("$AGENT_LABEL=${properties.name}")).exec().volumes.orEmpty()
            .filter { it.labels[JOB_LABEL] !in active }.forEach { runCatching { docker.removeVolumeCmd(it.name).exec() } }
        pruneImages()
    }

    override fun close() = docker.close()

    private inner class DockerSandbox(private val jobId: String, private val container: String, private val volume: String) : Sandbox {
        private val closed = AtomicBoolean()

        override fun exec(command: List<String>, output: OutputStream, errors: OutputStream, timeout: Duration): Int? {
            val exec = try {
                docker.execCreateCmd(container).withCmd(*command.toTypedArray()).withAttachStdout(true).withAttachStderr(true).exec().id
            } catch (_: ConflictException) {
                throw SandboxEndedException()
            } catch (_: NotFoundException) {
                throw SandboxEndedException()
            }
            val stream = object : ResultCallback.Adapter<Frame>() {
                override fun onNext(frame: Frame) = (if (frame.streamType == StreamType.STDERR) errors else output).write(frame.payload)
            }
            docker.execStartCmd(exec).exec(stream)
            if (!stream.awaitCompletion(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                stream.close()
                return null
            }
            // the stream can also end because the container was removed or ran out of memory
            return runCatching { docker.inspectExecCmd(exec).exec().exitCodeLong?.toInt() }.getOrNull() ?: -1
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) remove(jobId, container, volume)
        }
    }
}
