package de.unistuttgart.iste.meitrex.programming.persistence

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.BuildNetwork
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingScoring
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionPolicyKind
import de.unistuttgart.iste.meitrex.generated.dto.TestVisibility
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.programming.json
import jakarta.persistence.AttributeConverter
import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.DynamicUpdate
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.module.kotlin.readValue
import java.time.OffsetDateTime
import java.util.UUID

/** Submissions, build jobs and results are written by many builds at once and are handled with SQL in `build` and `grading`. */
@Entity
@DynamicUpdate // a build of the solution and a lecturer can change it at the same time
@Table(name = "exercise", schema = "programming")
class ExerciseEntity(
    /** Id of the assessment and of the assignment. */
    @Id @Column(name = "assessment_id")
    override val id: UUID,
    val courseId: UUID,
    /** Random part of clone URLs; never changes. */
    val exerciseKey: String,
    val shortName: String,
    val languageTemplate: String,
    var problemStatement: String,
    var totalCredits: Double,
    var releaseDate: OffsetDateTime?,
    var dueDate: OffsetDateTime?,
    var buildImage: String,
    @Convert(converter = PhasesConverter::class)
    var buildPhases: List<BuildProtocol.Phase>,
    /** What is taken from a student's repository into the build; "." takes everything. */
    @Convert(converter = StringsConverter::class)
    var assignmentPaths: List<String>,
    /** Directory of the tests repository that builds of students get only at the release of the results. */
    var hiddenTests: String?,
    var timeoutSeconds: Int,
    var cpuMillis: Int,
    var memoryMb: Int,
    @Enumerated(EnumType.STRING)
    var scoring: ProgrammingScoring = ProgrammingScoring.LATEST,
    @Enumerated(EnumType.STRING)
    var policy: SubmissionPolicyKind = SubmissionPolicyKind.NONE,
    var policyLimit: Int? = null,
    var policyPenalty: Double? = null,
    @Enumerated(EnumType.STRING)
    var network: BuildNetwork = BuildNetwork.NONE,
    var localClone: Boolean = true,
    var eduide: Boolean = true,
    var eduideTemplate: String? = null,
    /** The solution has passed all tests once. Until then students cannot start. */
    var ready: Boolean = false,
    /** Search knows the problem statement. */
    var statementPublished: Boolean = false,
    /** When the results of AFTER_DUE_DATE tests were shown. */
    var resultsReleasedAt: OffsetDateTime? = null,
) : WithId<UUID> {
    /** Whether builds of students are without the directory [hiddenTests] now. Without a due date there is no moment to run it later. */
    val holdsBackTests get() = hiddenTests != null && dueDate != null && resultsReleasedAt == null

    fun isReleased(at: OffsetDateTime) = releaseDate?.isAfter(at) != true

    /** An extension never shortens: if the exercise is due later than it, the exercise's date holds. */
    fun dueDateFor(participation: ParticipationEntity): OffsetDateTime? = dueDate?.let { maxOf(it, participation.dueDateOverride ?: it) }
}

@Entity
@Table(name = "repository", schema = "programming")
class RepositoryEntity(
    @Id override val id: UUID,
    val exerciseId: UUID,
    @Enumerated(EnumType.STRING)
    val kind: ProgrammingRepositoryKind,
    /** Last part of the clone URL, without ".git". */
    val slug: String,
    var headSha: String,
) : WithId<UUID>

@Entity
@DynamicUpdate // a grading and an extension can happen at the same time
@Table(name = "participation", schema = "programming")
class ParticipationEntity(
    @Id override val id: UUID,
    val exerciseId: UUID,
    val userId: UUID,
    val repositoryId: UUID,
    val startedAt: OffsetDateTime,
    var dueDateOverride: OffsetDateTime? = null,
    /** Credits last written to the assignment's grading. */
    var reportedCredits: Double? = null,
    /** Correctness last published as progress. */
    var progressCorrectness: Double? = null,
) : WithId<UUID>

enum class TokenPurpose { CLONE, IDE, STAFF }

@Entity
@Table(name = "git_token", schema = "programming")
class GitTokenEntity(
    @Id override val id: String,
    val userId: UUID,
    val exerciseId: UUID,
    /** Null: every repository of the exercise that the user's role allows. */
    val repositoryId: UUID?,
    @Enumerated(EnumType.STRING)
    val purpose: TokenPurpose,
    val expiresAt: OffsetDateTime,
    var revokedAt: OffsetDateTime? = null,
) : WithId<String>

@Entity
@Table(name = "test_case", schema = "programming")
class TestCaseEntity(
    @Id override val id: UUID,
    val exerciseId: UUID,
    val name: String,
    var displayName: String? = null,
    var weight: Double = 1.0,
    @Enumerated(EnumType.STRING)
    var visibility: TestVisibility = TestVisibility.ALWAYS,
    var itemId: UUID? = null,
    /** Reported by the last build of the solution. */
    var active: Boolean = true,
    /** Lies in the directory [ExerciseEntity.hiddenTests]. */
    var heldBack: Boolean = false,
) : WithId<UUID>

class PhasesConverter : AttributeConverter<List<BuildProtocol.Phase>, String> {
    override fun convertToDatabaseColumn(value: List<BuildProtocol.Phase>): String = json.writeValueAsString(value)
    override fun convertToEntityAttribute(value: String): List<BuildProtocol.Phase> = json.readValue(value)
}

class StringsConverter : AttributeConverter<List<String>, String> {
    override fun convertToDatabaseColumn(value: List<String>): String = json.writeValueAsString(value)
    override fun convertToEntityAttribute(value: String): List<String> = json.readValue(value)
}

interface ExerciseRepository : MeitrexRepository<ExerciseEntity, UUID> {
    fun findByExerciseKey(exerciseKey: String): ExerciseEntity?
    fun findByCourseId(courseId: UUID): List<ExerciseEntity>
}

interface RepositoryRepository : MeitrexRepository<RepositoryEntity, UUID> {
    fun findByExerciseIdAndSlug(exerciseId: UUID, slug: String): RepositoryEntity?
    fun findByExerciseIdIn(exerciseIds: Collection<UUID>): List<RepositoryEntity>
    fun findByExerciseIdAndKindNot(exerciseId: UUID, kind: ProgrammingRepositoryKind): List<RepositoryEntity>
    fun findByExerciseIdAndKind(exerciseId: UUID, kind: ProgrammingRepositoryKind): RepositoryEntity
}

interface ParticipationRepository : MeitrexRepository<ParticipationEntity, UUID> {
    fun findByExerciseId(exerciseId: UUID): List<ParticipationEntity>
    fun findByExerciseIdAndUserId(exerciseId: UUID, userId: UUID): ParticipationEntity?
    fun findByExerciseIdInAndUserId(exerciseIds: Collection<UUID>, userId: UUID): List<ParticipationEntity>
    fun findByRepositoryId(repositoryId: UUID): ParticipationEntity?
    fun findByUserId(userId: UUID): List<ParticipationEntity>
}

interface GitTokenRepository : MeitrexRepository<GitTokenEntity, String> {
    fun findByUserIdAndExerciseIdAndRevokedAtIsNull(userId: UUID, exerciseId: UUID): List<GitTokenEntity>
}

interface TestCaseRepository : MeitrexRepository<TestCaseEntity, UUID> {
    fun findByExerciseIdOrderByName(exerciseId: UUID): List<TestCaseEntity>
    fun findByExerciseIdIn(exerciseIds: Collection<UUID>): List<TestCaseEntity>
}

/**
 * Whoever changes an exercise, or what counts in it, holds this lock and reads the exercise after it. Gradings of single
 * submissions share it. It comes before every other lock.
 */
fun JdbcClient.lockExercise(id: UUID, shared: Boolean = false) {
    sql("select assessment_id from programming.exercise where assessment_id = :id for ${if (shared) "share" else "no key update"}")
        .param("id", id).query(UUID::class.java).optional()
}
