package de.unistuttgart.iste.meitrex.buildagent

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** The application took the job back. */
class LeaseLostException : RuntimeException("The application took the job back.")

@Component
class CoreClient(private val properties: AgentProperties) {
    private val json = jacksonMapperBuilder().build()
    private val http = RestClient.builder()
        .baseUrl(properties.coreUrl.trimEnd('/') + BuildProtocol.PATH)
        .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer ${properties.secret}")
        .requestFactory(
            JdkClientHttpRequestFactory(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).build())
                .apply { setReadTimeout(Duration.ofSeconds(60)) },
        )
        .build()

    fun claim(): BuildProtocol.Job? = http.post().uri("/claim").contentType(MediaType.APPLICATION_JSON)
        .body(BuildProtocol.ClaimRequest(properties.name)).retrieve().body<BuildProtocol.Job>()

    fun downloadInput(job: BuildProtocol.Job, target: Path) = leased {
        http.get().uri("/jobs/{id}/input", job.jobId).header(BuildProtocol.LEASE_HEADER, job.leaseToken).exchange { _, response ->
            if (response.statusCode == HttpStatus.CONFLICT) throw LeaseLostException()
            check(response.statusCode.is2xxSuccessful) { "The application answered ${response.statusCode} to the request for the files" }
            response.body.use { Files.copy(it, target) }
        }
    }

    /** False if the build shall stop. */
    fun heartbeat(job: BuildProtocol.Job, phase: String?): Boolean =
        !post(job, "heartbeat", BuildProtocol.HeartbeatRequest(phase)).body<BuildProtocol.HeartbeatResponse>()!!.cancel

    fun result(job: BuildProtocol.Job, result: BuildProtocol.Result) = leased { post(job, "result", fit(result)).toBodilessEntity() }

    /** The application refuses larger results, so logs and messages are cut until it fits. The outcomes of tests stay complete. */
    private fun fit(result: BuildProtocol.Result): ByteArray {
        var bytes = json.writeValueAsBytes(result)
        var share = 1.0
        while (bytes.size > BuildProtocol.MAX_RESULT_BYTES) {
            share = if (share > 0.01) share / 2 else 0.0
            val maxLog = (properties.maxLogKb * 1024 * share).toInt()
            val maxMessage = (BuildProtocol.MAX_MESSAGE_LENGTH * share).toInt()
            val cut = result.copy(
                phases = result.phases.map { it.copy(log = it.log.take(maxLog)) },
                tests = result.tests.map { it.copy(message = it.message?.take(maxMessage)) },
                truncated = true,
            )
            bytes = json.writeValueAsBytes(cut)
            // only absurd names are left
            if (share == 0.0 && bytes.size > BuildProtocol.MAX_RESULT_BYTES) {
                bytes = json.writeValueAsBytes(cut.copy(outcome = BuildProtocol.Outcome.BUILD_FAILED, tests = emptyList()))
            }
        }
        return bytes
    }

    fun failure(job: BuildProtocol.Job, failure: BuildProtocol.Failure) = leased { post(job, "failure", failure).toBodilessEntity() }

    private fun post(job: BuildProtocol.Job, action: String, body: Any) = http.post().uri("/jobs/{id}/$action", job.jobId)
        .header(BuildProtocol.LEASE_HEADER, job.leaseToken).contentType(MediaType.APPLICATION_JSON).body(body).retrieve()

    private fun <T> leased(action: () -> T): T = try {
        action()
    } catch (_: HttpClientErrorException.Conflict) {
        throw LeaseLostException()
    }
}
