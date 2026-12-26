package de.unistuttgart.iste.meitrex.contracts.programming

import java.util.UUID

/** Messages between the application and the build agents, `/internal/build-agent/v1`. Shared so that both sides cannot drift apart. */
object BuildProtocol {
    const val PATH = "/internal/build-agent/v1"
    const val LEASE_HEADER = "X-Lease"

    /** Part of the protocol: an agent cuts a result to these, and the application refuses more. They are no settings, because both sides must agree. */
    const val MAX_RESULT_BYTES = 20 * 1024 * 1024
    const val MAX_TESTS = 5_000
    const val MAX_MESSAGE_LENGTH = 5_000

    /** Exit code with which a script says that the code under test keeps it from writing its results. */
    const val RESULTS_BLOCKED = 200

    /** Exit code with which a script says that the code under test has changed how the test program reports its results. */
    const val RESULTS_CHANGED = 100

    data class ClaimRequest(val agentName: String)

    data class Job(
        val jobId: UUID,
        val leaseToken: String,
        val image: String,
        val phases: List<Phase>,
        val network: Network,
        val timeoutSeconds: Int,
        val cpuMillis: Int,
        val memoryMb: Int,
        /**
         * Directory with hidden tests. The agent then builds a second time without it, as builds of students run before the
         * release, and reports the difference as [Result.hiddenTests].
         */
        val hiddenTests: String? = null,
    )

    enum class Network { NONE, EGRESS }

    data class Phase(
        val name: String,
        /** Shell script, run in the workspace. */
        val script: String,
        /** Globs of JUnit XML files. A phase that has some may fail: its tests decide. */
        val resultPaths: List<String> = emptyList(),
        /** Students see the output when this phase fails. */
        val studentLog: Boolean = false,
        /** What students read instead of the output when this phase fails. */
        val studentMessage: String? = null,
    )

    data class HeartbeatRequest(val phase: String?)

    data class HeartbeatResponse(val cancel: Boolean)

    data class Result(
        val outcome: Outcome,
        val phases: List<PhaseResult>,
        val tests: List<Test>,
        /** Something was cut because it exceeded a limit. */
        val truncated: Boolean,
        /** More tests or result files than any exercise has. Then there are no [tests]: nobody can say which are real. */
        val tooManyResults: Boolean = false,
        /** Names of the [tests] in the directory [Job.hiddenTests]. */
        val hiddenTests: List<String> = emptyList(),
    )

    enum class Outcome { SUCCEEDED, BUILD_FAILED, TIMED_OUT }

    /** [exitCode] is null if the phase was stopped. */
    data class PhaseResult(val name: String, val exitCode: Int?, val durationMs: Long, val log: String)

    data class Test(val name: String, val outcome: TestOutcome, val message: String?, val durationMs: Int?)

    enum class TestOutcome { PASSED, FAILED, SKIPPED }

    /** The agent could not run the build. Never the student's fault, never graded. */
    data class Failure(val reason: String, val retryable: Boolean)
}
