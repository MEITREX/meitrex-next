package de.unistuttgart.iste.meitrex.contracts.programming

import java.util.UUID

/** Implemented by the programming module. */
interface ProgrammingApi {
    /** What the student may see of their counted submission: no hidden or unreleased tests. Null without a finished build. */
    fun visibleResult(userId: UUID, assessmentId: UUID): VisibleResult?
}

data class VisibleResult(
    val commitSha: String,
    val credits: Double,
    val maxCredits: Double,
    val buildFailed: Boolean,
    /** Compiler output and hints for students; null if there is nothing to say. */
    val buildLog: String?,
    val tests: List<Test>,
) {
    data class Test(val name: String, val passed: Boolean, val message: String?)
}
