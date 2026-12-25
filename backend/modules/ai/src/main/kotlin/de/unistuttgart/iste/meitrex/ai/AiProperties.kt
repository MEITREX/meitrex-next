package de.unistuttgart.iste.meitrex.ai

import de.unistuttgart.iste.meitrex.ai.llm.ModelRole
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import java.time.Duration

@ConfigurationProperties("meitrex.ai")
class AiProperties(
    /** Without it no model is ever called. */
    val enabled: Boolean = false,
    /** An OpenAI-compatible API including its version path, for example http://litellm:4000/v1. */
    val baseUrl: String = "",
    val apiKey: String = "",
    val models: Models = Models(),
    /** Sent with embedding requests if set; otherwise the model decides. */
    val embeddingDimensions: Int? = null,
    /** Text some embedding models want before a question. */
    val embeddingQueryPrefix: String = "",
    /** The same before a piece of a document. */
    val embeddingDocumentPrefix: String = "",
    /** Whether the transcription model supports verbose_json with the times of each segment. */
    val transcriptionTimestamps: Boolean = true,
    /** Which model role a task of [de.unistuttgart.iste.meitrex.contracts.ai.AiApi] uses; UTILITY if it is not listed. */
    val tasks: Map<String, ModelRole> = mapOf("uml-feedback" to ModelRole.CHAT),
    val timeouts: Timeouts = Timeouts(),
    /** Turns that run at the same time in this process. */
    val maxConcurrentTurns: Int = 20,
    val ingestion: Ingestion = Ingestion(),
    /** Whether this process works on queued jobs and cleans up. */
    val background: Boolean = true,
) {
    /** Names of the models; a blank one switches off what depends on it. */
    class Models(
        /** Tutor and feedback on code. */
        val chat: String = "",
        /** Titles, summaries, tags, hints; without it, the chat model does this. */
        val utility: String = "",
        /** Checks whether a cited page supports the statement. */
        val verifier: String = "",
        /** Search by meaning; without it, only words are found. */
        val embedding: String = "",
        /** Reads pages and video frames that contain no text. */
        val vision: String = "",
        /** Speech of recordings. */
        val transcription: String = "",
        /** Puts the best results of a search into a better order. */
        val rerank: String = "",
    )

    class Timeouts(
        /** Until the connection to the API stands. */
        val connect: Duration = Duration.ofSeconds(5),
        /** The longest wait for the first or next piece of an answer. */
        val read: Duration = Duration.ofSeconds(60),
        /** For everything the tutor does to answer one question. */
        val turn: Duration = Duration.ofSeconds(120),
        /** For one call outside a chat, such as a summary or a transcript. */
        val call: Duration = Duration.ofMinutes(5),
        /** For each part of a search that calls a model; afterwards the search does without it. */
        val search: Duration = Duration.ofSeconds(3),
    )

    class Ingestion(
        /** Files that are processed at the same time. */
        val fileWorkers: Int = 2,
        /** Smaller jobs, such as vectors and summaries, at the same time. */
        val lightWorkers: Int = 4,
        val maxAttempts: Int = 5,
    )

    init {
        require(!enabled || baseUrl.isNotBlank()) { "meitrex.ai.base-url must be set if meitrex.ai.enabled is true" }
    }
}

@ConfigurationProperties("meitrex.docproc")
class DocprocProperties(
    /** Without it uploads work, but have no preview, segments or search. */
    val enabled: Boolean = true,
    /** Address of the service docproc. */
    val url: String = "http://localhost:8080",
    /** The same value as DOCPROC_TOKEN of the service. */
    val token: String = "",
    /**
     * From how many points in common a video frame and a page count as the same. Wrong pairs of synthetic slides had up to 25,
     * right ones at least 90; recordings of real lectures have not been measured.
     */
    val matchMinInliers: Int = 40,
)

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiProperties::class, DocprocProperties::class)
class AiConfiguration
