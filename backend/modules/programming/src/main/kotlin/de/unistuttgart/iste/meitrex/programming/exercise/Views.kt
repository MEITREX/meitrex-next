package de.unistuttgart.iste.meitrex.programming.exercise

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.generated.dto.BuildPhase
import de.unistuttgart.iste.meitrex.generated.dto.BuildStatus
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepository
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingTestCase
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionPolicy
import de.unistuttgart.iste.meitrex.generated.dto.TestOutcome
import de.unistuttgart.iste.meitrex.generated.dto.TestVisibility
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.programming.build.ResultRow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionRow
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.git.GitAccess
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import de.unistuttgart.iste.meitrex.programming.now
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationEntity
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryEntity
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseRepository
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.net.URI
import java.time.OffsetDateTime
import java.util.UUID

/*
 * Sources of the GraphQL types. They carry who is looking, so that every nested field shows the same person the same thing.
 * What costs a query of its own is resolved in ProgrammingController.
 */

class ExerciseView(val entity: ExerciseEntity, val viewer: LoggedInUser) {
    val isStaff = viewer.hasAccessToCourse(entity.courseId, UserRoleInCourse.TUTOR)
    val assessmentId get() = entity.id
    val shortName get() = entity.shortName
    val languageTemplate get() = entity.languageTemplate
    val totalCredits get() = entity.totalCredits
    val ready get() = entity.ready
    val releaseDate get() = entity.releaseDate
    val dueDate get() = entity.dueDate
    val scoring get() = entity.scoring
    val policy get() = SubmissionPolicy(entity.policy, entity.policyLimit, entity.policyPenalty)
    val localClone get() = entity.localClone
}

class SetupView(val exercise: ExerciseView) {
    private val entity get() = exercise.entity
    val buildImage get() = entity.buildImage
    val buildPhases get() = entity.buildPhases.map { BuildPhase(it.name, it.script, it.resultPaths, it.studentLog, it.studentMessage) }
    val assignmentPaths get() = entity.assignmentPaths
    val hiddenTests get() = entity.hiddenTests
    val network get() = entity.network
    val timeoutSeconds get() = entity.timeoutSeconds
    val cpuMillis get() = entity.cpuMillis
    val memoryMb get() = entity.memoryMb
    val eduide get() = entity.eduide
    val eduideTemplate get() = entity.eduideTemplate
}

class ParticipationView(
    val entity: ParticipationEntity,
    val repository: ProgrammingRepository,
    val dueDate: OffsetDateTime?,
    /** Newest first. */
    val all: List<SubmissionView>,
    val counted: SubmissionView?,
    val pushBlockedReason: String?,
) {
    val id get() = entity.id
    val userId get() = entity.userId
    val canPush get() = pushBlockedReason == null
    val submissionCount get() = all.count { it.row.counts }
}

class SubmissionView(val row: SubmissionRow, val build: BuildStatus, val result: ResultView?) {
    val id get() = row.id
    val commitSha get() = row.commitSha
    val pushedAt get() = row.pushedAt
}

/** [showsAll]: not only the tests that are always visible. Tests with NEVER are for staff alone. */
class ResultView(val row: ResultRow, val isStaff: Boolean, val showsAll: Boolean, val maxCredits: Double, val unreleasedTests: Int) {
    val buildFailed get() = row.buildFailed
    val credits get() = row.credits(full = showsAll)
    val penalty get() = row.penalty

    /** Never for students: it would teach them what to avoid. */
    val suspicions get() = if (isStaff) row.suspicions.map { it.text } else emptyList()

    fun shows(visibility: TestVisibility) = when (visibility) {
        TestVisibility.ALWAYS -> true
        TestVisibility.AFTER_DUE_DATE -> showsAll
        TestVisibility.NEVER -> isStaff
    }

    companion object {
        fun of(row: ResultRow, exercise: ExerciseEntity, tests: List<TestCaseEntity>, isStaff: Boolean): ResultView {
            val showsAll = isStaff || GradingService.showsAllResults(exercise, tests)
            val counting = tests.filter { it.active && it.visibility != TestVisibility.NEVER }
            val hidden = counting.filter { it.id in row.missingTests || !showsAll && it.visibility == TestVisibility.AFTER_DUE_DATE }
            val total = counting.sumOf { it.weight }
            val share = if (total == 0.0) 1.0 else 1 - hidden.sumOf { it.weight } / total
            return ResultView(row, isStaff, showsAll, exercise.totalCredits * share, hidden.size)
        }
    }
}

data class TestResultRow(
    val resultId: UUID,
    val testCaseId: UUID,
    val name: String,
    val visibility: TestVisibility,
    val outcome: TestOutcome,
    val message: String?,
    val durationMs: Int?,
)

@Component
class Views(
    private val submissions: SubmissionStore,
    private val repositories: RepositoryRepository,
    private val testCases: TestCaseRepository,
    private val access: GitAccess,
    private val contents: ContentApi,
    private val cloneUrls: CloneUrls,
    private val jdbc: JdbcClient,
) {
    /** In the order of [pairs]: one exercise with many participants for staff, or many exercises of one student. */
    fun participations(pairs: List<Pair<ExerciseView, ParticipationEntity>>): List<ParticipationView> {
        val rows = submissions.ofParticipations(pairs.map { it.second.id })
        val repositoriesById = repositories.findAllById(pairs.map { it.second.repositoryId }).associateBy { it.id }
        val tests = testCases.findByExerciseIdIn(pairs.map { it.first.entity.id }.distinct()).groupBy { it.exerciseId }
        val positions = positions(rows.values.flatten())
        val availableTo = mutableMapOf<UUID, Set<UUID>>()
        fun isAvailable(exercise: ExerciseView) = exercise.entity.id in availableTo.getOrPut(exercise.viewer.id) {
            contents.contentIdsAvailableTo(exercise.viewer.id, pairs.map { it.first.entity.courseId }.distinct()).toSet()
        }
        return pairs.map { (exercise, participation) ->
            participation(
                exercise, participation, rows[participation.id].orEmpty(), repositoriesById.getValue(participation.repositoryId),
                tests[exercise.entity.id].orEmpty(), positions, { isAvailable(exercise) },
            )
        }
    }

    fun participation(exercise: ExerciseView, participation: ParticipationEntity) = participations(listOf(exercise to participation)).single()

    private fun participation(
        exercise: ExerciseView,
        participation: ParticipationEntity,
        rows: List<SubmissionRow>,
        repository: RepositoryEntity,
        tests: List<TestCaseEntity>,
        positions: Map<UUID, Int>,
        isAvailable: () -> Boolean,
    ): ParticipationView {
        val views = rows.map { submission(exercise, it, tests, positions) }
        val released = GradingService.showsAllResults(exercise.entity, tests)
        val counted = GradingService.counted(exercise.entity, rows, showsAll = released)
        // the course was checked for the viewer already; for others the role spares one question to the course module per student
        val role = if (exercise.isStaff || participation.userId != exercise.viewer.id) UserRoleInCourse.TUTOR else UserRoleInCourse.STUDENT
        return ParticipationView(
            participation,
            repository(exercise, repository),
            exercise.entity.dueDateFor(participation),
            views,
            views.find { it.id == counted?.id },
            access.pushRefusal(exercise.entity, participation, role, rows.count { it.counts }, isAvailable),
        )
    }

    fun submission(exercise: ExerciseView, row: SubmissionRow, tests: List<TestCaseEntity>, positions: Map<UUID, Int> = positions(listOf(row))): SubmissionView {
        val result = row.result?.let { ResultView.of(it, exercise.entity, tests, exercise.isStaff) }
        return SubmissionView(row, row.toStatus(positions, exercise.isStaff), result)
    }

    /** The newest build of template or solution. */
    fun staffBuild(exercise: ExerciseView, kind: ProgrammingRepositoryKind): SubmissionView? {
        val repository = repositories.findByExerciseIdAndKind(exercise.entity.id, kind)
        val row = submissions.ofRepositories(listOf(repository.id))[repository.id]?.firstOrNull() ?: return null
        return submission(exercise, row, testCases.findByExerciseIdOrderByName(exercise.entity.id))
    }

    fun repository(exercise: ExerciseView, repository: RepositoryEntity) =
        ProgrammingRepository(repository.id, repository.kind, URI(cloneUrls.of(exercise.entity.exerciseKey, repository.slug)).toURL(), repository.headSha)

    fun testResults(results: List<ResultView>): Map<UUID, List<TestResultRow>> {
        if (results.isEmpty()) return emptyMap()
        val byId = results.associateBy { it.row.id }
        return jdbc.sql(
            """select r.result_id, r.test_case_id, coalesce(t.display_name, t.name) as name, t.visibility, r.outcome, r.message, r.duration_ms
               from programming.test_result r join programming.test_case t on t.id = r.test_case_id
               where r.result_id in (:ids) and t.active order by name""",
        ).param("ids", byId.keys).query { row, _ ->
            TestResultRow(
                row.getObject("result_id", UUID::class.java), row.getObject("test_case_id", UUID::class.java), row.getString("name"),
                TestVisibility.valueOf(row.getString("visibility")), TestOutcome.valueOf(row.getString("outcome")), row.getString("message"),
                row.getObject("duration_ms") as Int?,
            )
        }.list().filter { byId.getValue(it.resultId).shows(it.visibility) }.groupBy { it.resultId }
    }

    private fun positions(rows: List<SubmissionRow>) = submissions.queuePositions(rows.filter { it.isOpen }.map { it.id })
}

fun TestCaseEntity.toDto() = ProgrammingTestCase(id, name, displayName, weight, visibility, itemId, active, heldBack)
