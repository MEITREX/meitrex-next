package de.unistuttgart.iste.meitrex.programming.exercise

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.assignment.AssignmentApi
import de.unistuttgart.iste.meitrex.contracts.assignment.CodeGrading
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.generated.dto.AssignmentAssessment
import de.unistuttgart.iste.meitrex.generated.dto.BuildPhaseInput
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.CreateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateProgrammingExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingTestCaseInput
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionPolicyKind
import de.unistuttgart.iste.meitrex.generated.dto.TestVisibility
import de.unistuttgart.iste.meitrex.generated.dto.UpdateProgrammingExerciseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.FeatureDisabledException
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.programming.IdeAvailable
import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import de.unistuttgart.iste.meitrex.programming.ProgrammingSettings
import de.unistuttgart.iste.meitrex.programming.build.BuildPriority
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.build.uuid
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import de.unistuttgart.iste.meitrex.programming.git.GitTokens
import de.unistuttgart.iste.meitrex.programming.git.IssuedToken
import de.unistuttgart.iste.meitrex.programming.git.RepositoryRemoval
import de.unistuttgart.iste.meitrex.programming.grading.GradingService
import de.unistuttgart.iste.meitrex.programming.now
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryEntity
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.TestCaseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TokenPurpose
import de.unistuttgart.iste.meitrex.programming.persistence.lockExercise
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.UUID

private val SHORT_NAME = Regex("[a-z][a-z0-9-]{1,30}")
private val PHASE_NAME = Regex("[a-z][a-z0-9-]{0,29}")
private val ASSIGNMENT_PATH = Regex("\\.|[A-Za-z0-9_-][A-Za-z0-9_.-]*(/[A-Za-z0-9_-][A-Za-z0-9_.-]*)*")
private val RESULT_PATH = Regex("[A-Za-z0-9_*-][A-Za-z0-9_*.-]*(/[A-Za-z0-9_*-][A-Za-z0-9_*.-]*)*")
private val IMAGE = Regex("[a-z0-9][A-Za-z0-9._:/@-]{0,254}")

@Service
@Transactional
class ExerciseService(
    private val properties: ProgrammingProperties,
    private val settings: SettingsService,
    private val ideAvailable: IdeAvailable,
    private val templates: LanguageTemplates,
    private val exercises: ExerciseRepository,
    private val repositories: RepositoryRepository,
    private val participations: ParticipationRepository,
    private val testCases: TestCaseRepository,
    private val submissions: SubmissionStore,
    private val storage: GitStorage,
    private val removal: RepositoryRemoval,
    private val tokens: GitTokens,
    private val pushes: PushService,
    private val grading: GradingService,
    private val cloneUrls: CloneUrls,
    private val courses: CourseApi,
    private val contents: ContentApi,
    private val assignments: AssignmentApi,
    private val events: DomainEvents,
    private val jdbc: JdbcClient,
    private val transaction: TransactionTemplate,
    private val limits: BuildLimits,
) {
    private val random = SecureRandom()

    // --- course administrators ---

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun create(assessmentInput: CreateAssessmentInput, input: CreateProgrammingExerciseInput, user: LoggedInUser): AssignmentAssessment {
        val courseId = courses.courseIdOfChapter(assessmentInput.metadata.chapterId)
        user.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        if (!properties.enabled || !settings.get(ProgrammingSettings.ENABLED, courseId)) throw FeatureDisabledException("Programming exercises")
        check(assessmentInput.metadata.type == ContentType.ASSIGNMENT) { "The content of a programming exercise must have the type ASSIGNMENT." }
        check(SHORT_NAME.matches(input.shortName)) { "The short name must start with a letter and have 2 to 31 lower case letters, digits or hyphens." }
        check(input.totalCredits > 0) { "The points must be positive." }
        check(input.requiredPercentage == null || input.requiredPercentage!! in 0.0..1.0) { "The required percentage must be between 0 and 1." }
        checkDates(input.releaseDate, input.dueDate)
        val template = templates.offeredById(input.languageTemplate)

        val ids = TemplateTree.entries.associateWith { UUID.randomUUID() }
        return withNewRepositories(ids.values) {
            val heads = ids.mapValues { (tree, id) -> storage.create(id, templates.files(template.id, tree), "Initial commit") }
            transaction.execute {
                val assessment = contents.createAssessment(courseId, assessmentInput) as AssignmentAssessment
                assignments.createCodeAssignment(courseId, assessment.id, input.totalCredits, input.requiredPercentage)
                val exercise = exercises.saveAndFlush(newExercise(assessment.id, courseId, template, input))
                for ((tree, id) in ids) {
                    val slug = "${exercise.shortName}-${tree.name.lowercase()}"
                    repositories.saveAndFlush(RepositoryEntity(id, exercise.id, ProgrammingRepositoryKind.valueOf(tree.name), slug, heads.getValue(tree)))
                }
                pushes.buildStaffRepositories(exercise, user.id)
                publishStatement(exercise)
                assessment
            }!!
        }
    }

    private fun newExercise(id: UUID, courseId: UUID, template: LanguageTemplate, input: CreateProgrammingExerciseInput) = ExerciseEntity(
        id = id,
        courseId = courseId,
        exerciseKey = randomKey(10),
        shortName = input.shortName,
        languageTemplate = template.id,
        problemStatement = input.problemStatement,
        totalCredits = input.totalCredits,
        releaseDate = input.releaseDate,
        dueDate = input.dueDate,
        buildImage = template.image,
        buildPhases = template.phases,
        assignmentPaths = template.assignmentPaths,
        hiddenTests = template.hiddenTests,
        timeoutSeconds = template.timeoutSeconds.coerceAtMost(limits.maxSeconds()),
        cpuMillis = template.cpuMillis.coerceAtMost(limits.maxCpu()),
        memoryMb = template.memoryMb.coerceAtMost(limits.maxMemory()),
    )

    /** [cleared] names the fields that the client set to null on purpose. */
    fun update(assessmentId: UUID, input: UpdateProgrammingExerciseInput, cleared: Set<String>, user: LoggedInUser): ExerciseEntity {
        val exercise = toChange(assessmentId, user)
        val buildBefore = exercise.buildConfig()
        val gradingBefore = exercise.gradingRules()
        val dueBefore = exercise.dueDate
        val heldBackTests = exercise.holdsBackTests
        fun has(field: String, value: Any?) = value != null || field in cleared

        if (has("releaseDate", input.releaseDate)) exercise.releaseDate = input.releaseDate
        if (has("dueDate", input.dueDate)) exercise.dueDate = input.dueDate
        if (has("policyLimit", input.policyLimit)) exercise.policyLimit = input.policyLimit
        if (has("policyPenalty", input.policyPenalty)) exercise.policyPenalty = input.policyPenalty
        if (has("hiddenTests", input.hiddenTests)) exercise.hiddenTests = input.hiddenTests?.trim()?.trimEnd('/')?.ifBlank { null }
        if (has("eduideTemplate", input.eduideTemplate)) exercise.eduideTemplate = input.eduideTemplate?.ifBlank { null }
        input.totalCredits?.let {
            assignments.changeCodeCredits(exercise.id, it)
            exercise.totalCredits = it
        }
        input.scoring?.let { exercise.scoring = it }
        input.policy?.let { exercise.policy = it }
        input.localClone?.let { exercise.localClone = it }
        input.eduide?.let { exercise.eduide = it }
        input.buildImage?.let { exercise.buildImage = it.trim() }
        input.buildPhases?.let { phases -> exercise.buildPhases = phases.map { phase(it, exercise.buildPhases) } }
        input.assignmentPaths?.let { exercise.assignmentPaths = it.distinct() }
        input.network?.let { exercise.network = it }
        input.timeoutSeconds?.let { exercise.timeoutSeconds = it }
        input.cpuMillis?.let { exercise.cpuMillis = it }
        input.memoryMb?.let { exercise.memoryMb = it }
        input.problemStatement?.takeIf { it != exercise.problemStatement }?.let {
            exercise.problemStatement = it
            exercise.statementPublished = false
        }

        checkDates(exercise.releaseDate, exercise.dueDate)
        check(exercise.resultsReleasedAt == null || exercise.dueDate?.toInstant() == dueBefore?.toInstant()) { "The due date cannot be changed after the results of hidden tests were shown." }
        check(exercise.dueDate != null || !hasTestsAfterDueDate(exercise.id)) { "An exercise with tests that are shown after the due date needs a due date. Choose \"never\" for these tests first." }
        check(exercise.policy == SubmissionPolicyKind.NONE || (exercise.policyLimit ?: 0) > 0) { "The submission policy needs a limit of at least 1." }
        check(exercise.policy != SubmissionPolicyKind.PENALTY || (exercise.policyPenalty ?: 0.0) > 0) { "The submission policy needs a positive penalty." }
        check(exercise.localClone || (exercise.eduide && ideOpens(exercise))) { "Students need a way to work on the exercise: allow cloning, or the browser IDE if there is one." }
        if (exercise.buildConfig() != buildBefore) {
            checkBuild(exercise)
            pushes.buildStaffRepositories(exercise, user.id)
        }
        if (heldBackTests && !exercise.holdsBackTests) grading.completeResults(exercise)
        val isHidingMore = grading.hideHeldBackTests(exercise)
        if (isHidingMore || exercise.gradingRules() != gradingBefore) grading.regrade(exercise)
        publishStatement(exercise)
        return exercise
    }

    private fun ExerciseEntity.gradingRules() = listOf(totalCredits, scoring, policy, policyLimit, policyPenalty)

    /** Clients that do not know the message for students must not delete it. */
    private fun phase(input: BuildPhaseInput, before: List<BuildProtocol.Phase>) = BuildProtocol.Phase(
        input.name, input.script, input.resultPaths, input.studentLog,
        (input.studentMessage ?: before.find { it.name == input.name }?.studentMessage)?.ifBlank { null },
    )

    private fun checkDates(release: OffsetDateTime?, due: OffsetDateTime?) {
        check(release == null || due == null || due.isAfter(release)) { "The due date must be after the release date." }
    }

    private fun checkBuild(exercise: ExerciseEntity) = with(exercise) {
        check(IMAGE.matches(buildImage)) { "This is not the name of an image." }
        limits.problem(exercise)?.let { throw InvalidInputException(it) }
        check(buildPhases.size in 1..10 && buildPhases.map { it.name }.toSet().size == buildPhases.size) { "A build has 1 to 10 phases with different names." }
        check(buildPhases.all { PHASE_NAME.matches(it.name) && it.script.isNotBlank() && it.script.length <= 20_000 }) {
            "A phase needs a script and a name of lower case letters, digits and hyphens."
        }
        check(buildPhases.all { (it.studentMessage?.length ?: 0) <= 1000 }) { "The message for students is too long." }
        check(buildPhases.any { it.resultPaths.isNotEmpty() }) { "One phase must say where its test results are." }
        check(buildPhases.flatMap { it.resultPaths }.all { RESULT_PATH.matches(it) }) { "Paths of test results are relative, like build/test-results/*.xml." }
        check(assignmentPaths.isNotEmpty() && assignmentPaths.all { ASSIGNMENT_PATH.matches(it) }) { "Say which directories of the student's repository are used, like src." }
        hiddenTests?.let {
            check(ASSIGNMENT_PATH.matches(it) && it != "." && it.substringBefore('/') != "assignment") { "Say which directory of the tests repository has the hidden tests, like tests/hidden." }
        }
        checkLimit("time", timeoutSeconds, 10, limits.maxSeconds())
        checkLimit("CPU", cpuMillis, 100, limits.maxCpu())
        checkLimit("memory", memoryMb, 32, limits.maxMemory())
    }

    private fun checkLimit(name: String, value: Int, min: Int, max: Int) = check(value in min..max) { "The $name limit must be between $min and $max." }

    fun updateTestCases(assessmentId: UUID, input: List<ProgrammingTestCaseInput>, user: LoggedInUser): List<TestCaseEntity> {
        val exercise = toChange(assessmentId, user)
        val byId = testCases.findByExerciseIdOrderByName(assessmentId).associateBy { it.id }
        val items by lazy { (contents.contentsByIds(listOf(assessmentId)).single() as AssignmentAssessment).items.map { it.id }.toSet() }
        for (change in input) {
            val test = byId[change.id] ?: throw MeitrexNotFoundException("TestCase", change.id)
            check(change.weight >= 0 && change.weight.isFinite()) { "Weights cannot be negative." }
            check(change.itemId == null || change.itemId in items) { "The item does not belong to this assessment." }
            if (change.visibility == TestVisibility.AFTER_DUE_DATE && test.visibility != TestVisibility.AFTER_DUE_DATE) {
                check(exercise.dueDate != null) { "Tests can only be shown after the due date if there is one." }
                check(exercise.resultsReleasedAt == null) { "Students have already seen the results." }
            }
            check(change.visibility != TestVisibility.ALWAYS || !(test.heldBack && exercise.holdsBackTests)) {
                "The test ${test.name} is in the directory ${exercise.hiddenTests}, so it runs only at the release of the results. To show it at once, move it to another directory."
            }
            test.displayName = change.displayName?.ifBlank { null }
            test.weight = change.weight
            test.visibility = change.visibility
            test.itemId = change.itemId
        }
        testCases.flush()
        grading.regrade(exercise)
        return testCases.findByExerciseIdOrderByName(assessmentId)
    }

    /** Builds what counts for each student again, with the present tests and settings. Returns how many builds were queued. */
    fun rebuild(assessmentId: UUID, user: LoggedInUser): Int {
        val exercise = toChange(assessmentId, user)
        val showsAll = GradingService.showsAllResults(exercise, testCases.findByExerciseIdOrderByName(assessmentId))
        val rows = submissions.ofParticipations(participations.findByExerciseId(assessmentId).map { it.id })
        val counted = rows.values.mapNotNull { GradingService.counted(exercise, it, showsAll) }.filter { !it.isOpen }
        counted.forEach { pushes.rebuild(exercise, it, BuildPriority.REBUILD) }
        return counted.size
    }

    fun setExtension(participationId: UUID, dueDate: OffsetDateTime?, user: LoggedInUser): ParticipationEntity {
        val participation = participations.getOrThrow(participationId)
        val exercise = toChange(participation.exerciseId, user)
        check(exercise.resultsReleasedAt == null) { "The results of the hidden tests were already shown to all students." }
        check(dueDate == null || exercise.dueDate?.isBefore(dueDate) == true) { "An extension must be later than the due date of the exercise." }
        participation.dueDateOverride = dueDate
        return participation
    }

    // --- everybody ---

    /** Creates the user's repository from the template, or returns the one they have. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun start(assessmentId: UUID, user: LoggedInUser): ParticipationEntity {
        val exercise = enabledExercise(assessmentId)
        user.requireAccessToCourse(exercise.courseId)
        participations.findByExerciseIdAndUserId(assessmentId, user.id)?.let { return it }
        if (!user.isStaffOf(exercise)) {
            check(exercise.isReleased(now())) { "The exercise is not released yet." }
            check(exercise.dueDate?.isAfter(now()) != false) { "The due date has passed." }
            if (!contents.isAvailableToBeWorkedOn(assessmentId, user.id)) throw InvalidInputException("This content is not open yet.", "NOT_AVAILABLE")
            if (!exercise.ready) throw InvalidInputException("The exercise is still being prepared.", "NOT_READY")
        }
        val template = repositories.findByExerciseIdAndKind(assessmentId, ProgrammingRepositoryKind.TEMPLATE)
        val id = UUID.randomUUID()
        val participation = withNewRepositories(listOf(id)) {
            val head = storage.createFrom(id, template.id, template.headSha, "Start of the exercise")
            transaction.execute {
                // of two clicks at once the second finds what the first has made
                jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "$assessmentId/${user.id}").query().singleRow()
                participations.findByExerciseIdAndUserId(assessmentId, user.id) ?: run {
                    repositories.saveAndFlush(RepositoryEntity(id, assessmentId, ProgrammingRepositoryKind.STUDENT, "${exercise.shortName}-${randomKey(8)}", head))
                    assignments.upsertCodeGrading(CodeGrading(assessmentId, user.id, null, null))
                    participations.saveAndFlush(ParticipationEntity(UUID.randomUUID(), assessmentId, user.id, id, now()))
                }
            }!!
        }
        if (participation.repositoryId != id) storage.delete(id)
        return participation
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    fun requestBuild(repositoryId: UUID, user: LoggedInUser): UUID {
        val (exercise, _, _) = accessibleRepository(repositoryId, user)
        return pushes.requestBuild(repositoryId, user.id, asStaff = user.isStaffOf(exercise))
    }

    data class Credential(val token: IssuedToken, val cloneUrl: String)

    fun credential(repositoryId: UUID, user: LoggedInUser): Credential {
        val (exercise, repository, isOwner) = accessibleRepository(repositoryId, user)
        check(!isOwner || exercise.localClone || user.isStaffOf(exercise)) { "This exercise is made for the browser IDE." }
        val token = if (isOwner) tokens.issue(user.id, exercise.id, repository.id, TokenPurpose.CLONE) else tokens.issue(user.id, exercise.id, null, TokenPurpose.STAFF)
        return Credential(token, cloneUrls.of(exercise.exerciseKey, repository.slug))
    }

    /** Possible for every owner of a token, also when the course is over: the token can still read. */
    fun revokeCredentials(assessmentId: UUID, user: LoggedInUser) {
        if (!tokens.revoke(user.id, assessmentId)) user.requireAccessToCourse(exercises.getOrThrow(assessmentId).courseId, UserRoleInCourse.STUDENT)
    }

    /** The token opens this one repository only, because it stays in the workspace. */
    fun ideLink(repositoryId: UUID, user: LoggedInUser): String {
        val (exercise, repository) = accessibleRepository(repositoryId, user)
        val template = eduideTemplate(exercise)
        if (!exercise.eduide || template == null || !ideAvailable.isOn(exercise.courseId)) throw FeatureDisabledException("The browser IDE")
        val token = tokens.issue(user.id, exercise.id, repository.id, TokenPurpose.IDE)
        return cloneUrls.ide(template, exercise.shortName, cloneUrls.of(exercise.exerciseKey, repository.slug), token.token)
    }

    fun ideOpens(exercise: ExerciseEntity) = exercise.eduide && eduideTemplate(exercise) != null && ideAvailable.isOn(exercise.courseId)

    private fun eduideTemplate(exercise: ExerciseEntity) = exercise.eduideTemplate ?: templates.eduideTemplate(exercise.languageTemplate)

    // --- housekeeping ---

    /** Search shows problem statements to students, so it must not get them before the release. */
    fun publishStatement(exercise: ExerciseEntity) {
        if (exercise.statementPublished || !exercise.isReleased(now())) return
        exercise.statementPublished = true
        events.publish(
            AssessmentContentMutatedEvent(
                exercise.courseId, exercise.id, AssessmentType.PROGRAMMING,
                listOf(AssessmentContentMutatedEvent.TaskInformation(exercise.id, exercise.problemStatement)),
            ),
        )
    }

    fun publishReleasedStatements() {
        jdbc.sql("select assessment_id from programming.exercise where not statement_published and release_date <= now()").query(UUID::class.java).list()
            .filterNotNull().forEach { publishStatement(exercises.getOrThrow(it)) }
    }

    /** Tells members about exercises that students can start now. The update claims them, so that each is announced once. */
    fun announceNew() {
        val isNew = "not announced and ready and (release_date is null or release_date <= now()) and (due_date is null or due_date > now())"
        val enabledCourses = jdbc.sql("select distinct course_id from programming.exercise where $isNew").query(UUID::class.java).list()
            .filterNotNull().filter { settings.get(ProgrammingSettings.ENABLED, it) }
        if (enabledCourses.isEmpty()) return
        val announced = jdbc.sql("update programming.exercise set announced = true where $isNew and course_id in (:courses) returning assessment_id, course_id")
            .param("courses", enabledCourses).query { row, _ -> row.uuid("assessment_id")!! to row.uuid("course_id")!! }.list().toMap()
        contents.contentsByIds(announced.keys.toList()).forEach {
            val courseId = announced.getValue(it.id)
            val title = "New programming exercise: ${it.metadata.name}"
            events.publish(NotificationEvent(courseId, emptyList(), ServerSource.PROGRAMMING, title, "/courses/$courseId/assignment/${it.id}", ""))
        }
    }

    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) delete(exercises.findAllById(event.contentIds))
    }

    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation == CrudOperation.DELETE) delete(exercises.findByCourseId(event.courseId))
    }

    private fun delete(deleted: List<ExerciseEntity>) {
        if (deleted.isEmpty()) return
        val ids = mapOf("ids" to deleted.map { it.id })
        // nobody can start one of them any more, so no repository is overlooked
        jdbc.sql("select assessment_id from programming.exercise where assessment_id in (:ids) order by assessment_id for update").params(ids).query().listOfRows()
        removal.delete("exercise_id in (:ids)", ids)
        jdbc.sql("delete from programming.exercise where assessment_id in (:ids)").params(ids).update()
    }

    // --- access ---

    private fun toChange(assessmentId: UUID, user: LoggedInUser): ExerciseEntity {
        jdbc.lockExercise(assessmentId)
        return enabledExercise(assessmentId).also { user.requireAccessToCourse(it.courseId, UserRoleInCourse.ADMINISTRATOR) }
    }

    private fun enabledExercise(assessmentId: UUID): ExerciseEntity {
        if (!properties.enabled) throw FeatureDisabledException("Programming exercises")
        return exercises.getOrThrow(assessmentId)
    }

    data class RepositoryAccess(val exercise: ExerciseEntity, val repository: RepositoryEntity, val isOwner: Boolean)

    /** Students get the same answer for a repository of others as for one that does not exist. */
    private fun accessibleRepository(repositoryId: UUID, user: LoggedInUser): RepositoryAccess {
        if (!properties.enabled) throw FeatureDisabledException("Programming exercises")
        val repository = repositories.getOrThrow(repositoryId)
        val exercise = exercises.getOrThrow(repository.exerciseId)
        val isOwner = participations.findByRepositoryId(repositoryId)?.userId == user.id
        if (!user.isStaffOf(exercise) && !(isOwner && user.hasAccessToCourse(exercise.courseId))) throw MeitrexNotFoundException("Repository", repositoryId)
        return RepositoryAccess(exercise, repository, isOwner)
    }

    private fun LoggedInUser.isStaffOf(exercise: ExerciseEntity) = hasAccessToCourse(exercise.courseId, UserRoleInCourse.TUTOR)

    private fun hasTestsAfterDueDate(assessmentId: UUID) =
        testCases.findByExerciseIdOrderByName(assessmentId).any { it.visibility == TestVisibility.AFTER_DUE_DATE }

    /** Files take no part in transactions, and creating them would hold one open for long. So they come first and are removed if [action] fails. */
    private inline fun <T> withNewRepositories(ids: Collection<UUID>, action: () -> T): T {
        removal.expect(ids)
        try {
            return action()
        } catch (e: Throwable) {
            ids.forEach(storage::delete)
            throw e
        }
    }

    private fun randomKey(length: Int) = String(CharArray(length) { "abcdefghijklmnopqrstuvwxyz0123456789"[random.nextInt(36)] })

    private fun check(condition: Boolean, message: () -> String) {
        if (!condition) throw InvalidInputException(message())
    }
}
