package de.unistuttgart.iste.meitrex.programming.git

import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.hasAtLeastPermissionsOf
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.GlobalUserRole
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.generated.dto.SubmissionPolicyKind
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.programming.build.SubmissionStore
import de.unistuttgart.iste.meitrex.programming.now
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ExerciseRepository
import de.unistuttgart.iste.meitrex.programming.persistence.GitTokenEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationEntity
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryEntity
import de.unistuttgart.iste.meitrex.programming.persistence.RepositoryRepository
import de.unistuttgart.iste.meitrex.programming.persistence.TokenPurpose
import org.springframework.stereotype.Component
import java.util.UUID

sealed interface GitDecision {
    data class Allowed(val repository: RepositoryEntity, val exercise: ExerciseEntity, val userId: UUID) : GitDecision

    /** The repository does not exist, or the user must not learn that it does. */
    data object Hidden : GitDecision

    data class Refused(val reason: String) : GitDecision
}

@Component
class GitAccess(
    private val exercises: ExerciseRepository,
    private val repositories: RepositoryRepository,
    private val participations: ParticipationRepository,
    private val submissions: SubmissionStore,
    private val courses: CourseApi,
    private val contents: ContentApi,
    private val users: UserApi,
) {
    fun decide(token: GitTokenEntity, exerciseKey: String, slug: String, write: Boolean): GitDecision {
        val exercise = exercises.findByExerciseKey(exerciseKey) ?: return GitDecision.Hidden
        val repository = repositories.findByExerciseIdAndSlug(exercise.id, slug) ?: return GitDecision.Hidden
        if (token.exerciseId != exercise.id || (token.repositoryId != null && token.repositoryId != repository.id)) return GitDecision.Hidden
        // read on every request, so a token is worth nothing once its owner has left the course
        val role = courses.membershipsOfUser(token.userId).find { it.courseId == exercise.courseId }?.role
        val decision = role?.let { decideAs(it, token, exercise, repository, write) } ?: GitDecision.Hidden
        // asked last, because it takes a request to Keycloak
        if (decision is GitDecision.Allowed || role == UserRoleInCourse.ADMINISTRATOR || !isSuperUser(token.userId)) return decision
        return decideAs(UserRoleInCourse.ADMINISTRATOR, token, exercise, repository, write)
    }

    private fun decideAs(role: UserRoleInCourse, token: GitTokenEntity, exercise: ExerciseEntity, repository: RepositoryEntity, write: Boolean): GitDecision {
        val refusal = if (repository.kind == ProgrammingRepositoryKind.STUDENT) {
            val participation = participations.findByRepositoryId(repository.id) ?: return GitDecision.Hidden
            when {
                participation.userId != token.userId ->
                    if (!role.isStaff) return GitDecision.Hidden else "Only the student can push to this repository.".takeIf { write }
                token.purpose == TokenPurpose.CLONE && !exercise.localClone && !role.isStaff -> "Work on this exercise in the browser IDE."
                write -> pushRefusal(exercise, participation, role, submissions.countedSubmissions(participation.id))
                else -> null
            }
        } else {
            if (!role.isStaff) return GitDecision.Hidden
            "Only course administrators can push to this repository.".takeIf { write && role != UserRoleInCourse.ADMINISTRATOR }
        }
        return refusal?.let(GitDecision::Refused) ?: GitDecision.Allowed(repository, exercise, token.userId)
    }

    /** Null if the owner may push now, otherwise the reason in words for the owner. */
    fun pushRefusal(
        exercise: ExerciseEntity,
        participation: ParticipationEntity,
        role: UserRoleInCourse,
        countedSubmissions: Int,
        isAvailable: () -> Boolean = { contents.isAvailableToBeWorkedOn(exercise.id, participation.userId) },
    ): String? {
        val at = now()
        val due = exercise.dueDateFor(participation)
        val limit = exercise.policyLimit ?: Int.MAX_VALUE
        return when {
            due != null && !at.isBefore(due) -> "The due date has passed."
            exercise.policy == SubmissionPolicyKind.LOCK && countedSubmissions >= limit -> "All $limit allowed hand-ins are used."
            role.isStaff -> null
            !exercise.isReleased(at) -> "The exercise is not released."
            // asked last: they need other modules
            courses.membershipsOfUser(participation.userId, available = true).none { it.courseId == exercise.courseId } -> "The course is not open."
            !isAvailable() -> "This content is not open yet."
            else -> null
        }
    }

    private fun isSuperUser(userId: UUID) = users.userInfos(listOf(userId)).single()?.realmRoles.orEmpty().contains(GlobalUserRole.SUPER_USER)
}

val UserRoleInCourse.isStaff get() = hasAtLeastPermissionsOf(UserRoleInCourse.TUTOR)
