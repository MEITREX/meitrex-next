package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.programming.ProgrammingApi
import de.unistuttgart.iste.meitrex.contracts.programming.VisibleResult
import de.unistuttgart.iste.meitrex.generated.dto.TestOutcome
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.exercise.ResultView
import de.unistuttgart.iste.meitrex.programming.exercise.Views
import de.unistuttgart.iste.meitrex.programming.grading.BuildLogs
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class VisibleResults(
    private val exercises: ExerciseRepository,
    private val participations: ParticipationRepository,
    private val testCases: TestCaseRepository,
    private val submissions: SubmissionStore,
    private val views: Views,
    private val logs: BuildLogs,
) : ProgrammingApi {
    override fun visibleResult(userId: UUID, assessmentId: UUID): VisibleResult? {
        val exercise = exercises.findByIdOrNull(assessmentId) ?: return null
        val participation = participations.findByExerciseIdAndUserId(assessmentId, userId) ?: return null
        val tests = testCases.findByExerciseIdOrderByName(assessmentId)
        val showsAll = GradingService.showsAllResults(exercise, tests)
        val counted = GradingService.counted(exercise, submissions.ofParticipations(listOf(participation.id))[participation.id].orEmpty(), showsAll) ?: return null
        val result = ResultView.of(counted.result!!, exercise, tests, isStaff = false)
        return VisibleResult(
            commitSha = counted.commitSha,
            credits = result.credits,
            maxCredits = result.maxCredits,
            buildFailed = result.buildFailed,
            buildLog = logs.read(listOf(result.row.jobId), forStaff = false)[result.row.jobId],
            tests = views.testResults(listOf(result))[result.row.id].orEmpty().map { test ->
                VisibleResult.Test(
                    test.name, test.outcome == TestOutcome.PASSED,
                    test.message ?: when (test.outcome) {
                        TestOutcome.NOT_RUN -> "The test was not run."
                        TestOutcome.HELD_BACK -> "This hidden test ran only for the hand-in that counts."
                        TestOutcome.DUPLICATE -> "The test reported more than one result."
                        else -> null
                    },
                )
            },
        )
    }
}
