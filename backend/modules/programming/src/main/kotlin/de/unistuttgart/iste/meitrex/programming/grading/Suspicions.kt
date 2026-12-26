package de.unistuttgart.iste.meitrex.programming.grading

import com.fasterxml.jackson.annotation.JsonIgnore
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.programming.json
import tools.jackson.module.kotlin.readValue

private const val MAX_NAMED = 5
private const val MAX_LENGTH = 100

/** Something in a result that code which only solves the task does not cause. */
data class Suspicion(val sign: Sign, val tests: List<String> = emptyList()) {
    enum class Sign(val text: String) {
        RUNNER_FAILED("The test program ended with an error, although every test is reported as passed."),
        UNKNOWN_TESTS("Tests are reported as passed that the solution does not have"),
        TWO_RESULTS("These tests have more than one result"),
        HIDDEN_TESTS("There are results of hidden tests that were not part of this build"),
        TOO_MANY_RESULTS("The build left behind more test results than allowed, so none of them was used."),
        RESULTS_CHANGED("The code changed the test program, so that failed tests are reported as passed."),
        RESULTS_BLOCKED("The code kept the test program from writing its results."),
    }

    /** For staff. */
    @get:JsonIgnore
    val text
        get() = if (tests.isEmpty()) sign.text else {
            val more = tests.size - MAX_NAMED
            sign.text + ": " + tests.take(MAX_NAMED).joinToString { it.take(MAX_LENGTH) } + if (more > 0) " and $more more." else "."
        }
}

/**
 * Looks for traces of a manipulated result. Honest code that crashes, loops, ends the program or uses all memory leaves tests
 * out or fails them, so neither is a sign. A solution that makes every test pass from inside leaves no trace at all.
 *
 * [expected] are the tests that this build has to report, [heldBack] those that it cannot know. [known] are the tests of the
 * solution, or null if they were built with other tests than this submission: then names say nothing.
 */
fun suspicions(build: BuildProtocol.Result, resultPhases: Set<String>, expected: Set<String>, heldBack: Set<String>, known: Set<String>?): List<Suspicion> = buildList {
    val passed = build.tests.filter { it.outcome == BuildProtocol.TestOutcome.PASSED }.map { it.name }.toSet()
    val exitCodes = build.phases.filter { it.name in resultPhases }.map { it.exitCode }
    fun sign(sign: Suspicion.Sign, tests: Collection<String>) {
        if (tests.isNotEmpty()) add(Suspicion(sign, tests.sorted()))
    }
    if (build.tooManyResults) add(Suspicion(Suspicion.Sign.TOO_MANY_RESULTS))
    if (BuildProtocol.RESULTS_BLOCKED in exitCodes) add(Suspicion(Suspicion.Sign.RESULTS_BLOCKED))
    if (BuildProtocol.RESULTS_CHANGED in exitCodes) add(Suspicion(Suspicion.Sign.RESULTS_CHANGED))
    else if (build.outcome == BuildProtocol.Outcome.SUCCEEDED && exitCodes.any { it != 0 } && expected.isNotEmpty() &&
        passed.containsAll(expected) && build.tests.none { it.outcome == BuildProtocol.TestOutcome.FAILED }
    ) {
        add(Suspicion(Suspicion.Sign.RUNNER_FAILED))
    }
    val repeated = build.tests.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
    sign(Suspicion.Sign.TWO_RESULTS, repeated intersect passed)
    if (known != null) {
        sign(Suspicion.Sign.UNKNOWN_TESTS, passed - known)
        sign(Suspicion.Sign.HIDDEN_TESTS, passed intersect heldBack)
    }
}

/** What the build of the solution does as well is a property of the tests, not of the submission. */
fun List<Suspicion>.without(usual: List<Suspicion>) = mapNotNull { suspicion ->
    val same = usual.find { it.sign == suspicion.sign } ?: return@mapNotNull suspicion
    (suspicion.tests - same.tests.toSet()).ifEmpty { null }?.let { suspicion.copy(tests = it) }
}

internal fun readSuspicions(text: String?): List<Suspicion> = text?.let { json.readValue<List<Suspicion>>(it) }.orEmpty()
