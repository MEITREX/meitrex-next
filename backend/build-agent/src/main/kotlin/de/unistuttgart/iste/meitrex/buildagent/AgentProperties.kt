package de.unistuttgart.iste.meitrex.buildagent

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path

@ConfigurationProperties("meitrex.agent")
data class AgentProperties(
    /** Address of the application inside the deployment. */
    val coreUrl: String = "http://localhost:8080",
    /** The same value as the application's `meitrex.programming.agent-secret`. */
    val secret: String = "",
    val name: String = InetAddress.getLocalHost().hostName,
    /** Builds at the same time. */
    val slots: Int = 2,
    val executor: Executor = Executor.DOCKER,
    /** Second consent, beside the application's: without it a build that wants the internet is refused. */
    val allowEgress: Boolean = false,
    /** Space of a build for everything it writes. With Docker it is memory, on top of the exercise's memory limit. */
    val workspaceMb: Int = 1024,
    val pidsLimit: Long = 512,
    /** Output that is kept of each step of a build, in KB. The rest is cut off. It is in the memory of the agent. */
    val maxLogKb: Int = 1024,
    /** Files with test results of a build, in MB together. They are in the memory of the agent, too. With more, the build has no results. */
    val maxResultsMb: Int = 25,
    /** Number of these files. Test frameworks often write one for each class. */
    val maxResultFiles: Int = 200,
    val pullTimeoutSeconds: Long = 300,
    /** An image this agent pulled and has not used for this long is removed from the build host. 0 keeps them for ever. */
    val imageRetentionHours: Long = 24,
    val docker: Docker = Docker(),
    val kubernetes: Kubernetes = Kubernetes(),
) {
    enum class Executor { DOCKER, KUBERNETES }

    /** For files of running builds. Whatever is here when the agent starts was left by one that died. */
    val temporaryFiles: Path get() = Path.of(System.getProperty("java.io.tmpdir"), "meitrex-agent-" + name.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    fun temporaryFile(prefix: String, suffix: String? = null): Path = Files.createTempFile(Files.createDirectories(temporaryFiles), prefix, suffix)

    data class Docker(
        /** Runtime with stronger isolation, for example "runsc". */
        val runtime: String? = null,
        /**
         * Network for builds with internet access; needed if [allowEgress] is on. No default, because from Docker's own
         * "bridge" builds can reach this computer, its local network and the metadata service of a cloud.
         */
        val egressNetwork: String? = null,
    )

    data class Kubernetes(
        /** Holds nothing but builds; enforces Pod Security "restricted" and denies all traffic. */
        val namespace: String = "meitrex-builds",
        /** Any image with sh, tar, head and nc, pinned by digest. */
        val helperImage: String = "busybox:1.38.0@sha256:850f8d5ddea5167d5818f023fbbf809d9dcffc9d3c844e597e26b27b401ab7d5",
        val runtimeClassName: String? = null,
        val imagePullSecrets: List<String> = emptyList(),
        val nodeSelector: Map<String, String> = emptyMap(),
        /** Verify at start and every hour that the cluster really blocks the network of builds. */
        val networkProbe: Boolean = true,
    )
}
