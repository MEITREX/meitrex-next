package de.unistuttgart.iste.meitrex.scenario

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import org.assertj.core.api.Assertions.assertThat
import org.springframework.core.env.Environment
import tools.jackson.module.kotlin.readValue
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID

/** Stands in for the build agent. [lecturer] must see the exercises. */
class BuildAgent(private val app: Meitrex, private val lecturer: Client) {
    /** Runs the next build of [exercise]: of five tests the first [passed] pass. Builds of other scenarios go back into the queue. */
    fun build(exercise: UUID, passed: Int) {
        val others = mutableListOf<BuildProtocol.Job>()
        while (true) {
            val job: BuildProtocol.Job = json.readValue(callAsAgent("claim", BuildProtocol.ClaimRequest("scenario"), expected = 200))
            if (isBuilding(exercise)) {
                val tests = List(5) { BuildProtocol.Test("test$it", if (it < passed) BuildProtocol.TestOutcome.PASSED else BuildProtocol.TestOutcome.FAILED, null, 1) }
                callAsAgent("jobs/${job.jobId}/result", BuildProtocol.Result(BuildProtocol.Outcome.SUCCEEDED, emptyList(), tests, false), job.leaseToken)
                break
            }
            others += job
        }
        others.forEach { callAsAgent("jobs/${it.jobId}/failure", BuildProtocol.Failure("not mine", retryable = true), it.leaseToken) }
    }

    private fun isBuilding(exercise: UUID) = lecturer.run(
        """query(${'$'}id: UUID!) { findAssignmentsByAssessmentIds(assessmentIds: [${'$'}id]) { programmingExercise { setup {
             solutionBuild { build { state } } templateBuild { build { state } } participations { submissions(first: 1) { build { state } } }
           } } } }""",
        "id" to exercise,
    ).findValuesAsString("state").contains("RUNNING")

    private fun callAsAgent(path: String, message: Any, lease: String = "", expected: Int = 204): String {
        val request = HttpRequest.newBuilder(URI("http://localhost:${app.port}${BuildProtocol.PATH}/$path"))
            .header("Authorization", "Bearer ${app.bean<Environment>().getRequiredProperty("meitrex.programming.agent-secret")}")
            .header(BuildProtocol.LEASE_HEADER, lease).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(message))).build()
        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        assertThat(response.statusCode()).describedAs("$path: ${response.body()}").isEqualTo(expected)
        return response.body()
    }
}
