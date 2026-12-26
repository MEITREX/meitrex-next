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
    /**
     * How much the model of a role may think before it answers, sent as `reasoning_effort`, for example none, low or high; if a role is
     * not listed, the model decides. Models that think are much faster without it, and the tasks of UTILITY and VERIFIER hardly need it.
     */
    val reasoning: Map<ModelRole, String> = emptyMap(),
    val timeouts: Timeouts = Timeouts(),
    val tutor: Tutor = Tutor(),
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

    class Tutor(
        /** How often the tutor may ask the model for one question. It looks up material in all but the last round. Each one sends everything before it again. */
        val maxRounds: Int = 6,
        /** Look-ups in one round. */
        val maxCallsPerRound: Int = 6,
        /** Characters of a conversation that are sent with a new question. Older parts are replaced by a summary. Lower it for a model with a small context window. */
        val maxHistory: Int = 25_000,
    )

    class Timeouts(
        /** Until the connection to the API stands. */
        val connect: Duration = Duration.ofSeconds(5),
        /** The longest wait for the first or next piece of an answer. A server that loads its models on demand needs a minute or more for the first. */
        val read: Duration = Duration.ofSeconds(120),
        /** A question that finds all places taken waits this long for one, then the user is asked to try again. */
        val place: Duration = Duration.ofSeconds(10),
        /** For everything the tutor does to answer one question. */
        val turn: Duration = Duration.ofSeconds(120),
        /** For one call outside a chat, such as a summary or a transcript. */
        val call: Duration = Duration.ofMinutes(5),
        /** For comparing an answer with the pages it cites. The answer is there already; its sources stay unchecked if this is too short. */
        val verify: Duration = Duration.ofSeconds(60),
        /** For each part of a search that calls a model; afterwards the search does without it and finds only words. */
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
    /** Larger documents are not processed; they can still be downloaded. */
    val maxDocumentMb: Int = 200,
    /** Further pages of a document are left out. */
    val maxPages: Int = 1000,
    /** Larger recordings are not processed. The service keeps the file on its disk meanwhile. */
    val maxRecordingMb: Int = 4096,
    /** Longer recordings are not processed. */
    val maxRecordingHours: Int = 6,
)

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiProperties::class, DocprocProperties::class)
class AiConfiguration
