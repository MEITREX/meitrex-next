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
    val pullTimeoutSeconds: Long = 300,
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
        /** Any image with sh, tar, head and nc. */
        val helperImage: String = "busybox:1.37",
        val runtimeClassName: String? = null,
        val imagePullSecrets: List<String> = emptyList(),
        val nodeSelector: Map<String, String> = emptyMap(),
        /** Verify at start that the cluster really blocks the network of builds. */
        val networkProbe: Boolean = true,
    )
}
