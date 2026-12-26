package de.unistuttgart.iste.meitrex.contracts.event

import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Something that happened in one module and that others may react to. Publish through `DomainEvents`; listen with
 * `@ApplicationModuleListener`, which runs after the publishing transaction commits, in its own transaction, and is
 * repeated after a crash. Listeners must therefore be idempotent.
 */
sealed interface DomainEvent

enum class CrudOperation { CREATE, UPDATE, DELETE }

enum class AssessmentType { QUIZ, FLASHCARDS, ASSIGNMENT, SUBMISSION, UML_EXERCISE, PROGRAMMING }

enum class MediaType { AUDIO, VIDEO, IMAGE, PRESENTATION, DOCUMENT, URL }

enum class HexadPlayerType { ACHIEVER, PLAYER, SOCIALISER, FREE_SPIRIT, PHILANTHROPIST, DISRUPTOR }

enum class ForumActivity { THREAD, QUESTION, ANSWER, INFO, ANSWER_ACCEPTED }

enum class TutorCategory { SYSTEM, LECTURE, UNRECOGNIZABLE, OTHER, ERROR, CODE_FEEDBACK }

/**
 * What a notification is about, or the part of the application it comes from. The last three are for single people: only those
 * who can open the course now get them, and each has its own switch in the settings of a user.
 */
enum class ServerSource { COURSE, CHAPTER, CONTENT, MEDIA, GAMIFICATION, REWARD, SKILL, FLASHCARD, QUIZ, TUTOR, PROGRAMMING, MENTION, REPLY, GRADE }

// --- user ---

/**
 * What is stored about [userId] has to go: in the course [courseId], or everywhere if it is null. Every module that
 * stores something with the id of a user listens. What others still need, such as posts in a discussion, stays under the id
 * [DELETED_USER]. For a whole user the event is sent a second time about a day later, because an event that was on its
 * way may have stored something after the first one.
 */
data class UserDataDeletionEvent(val userId: UUID, val courseId: UUID?) : DomainEvent

/** Others see [userId] as [name] from now on. Whoever has stored the old name in a text replaces it: it may have been the user name. */
data class UserRenamedEvent(val userId: UUID, val name: String) : DomainEvent

/** Stands for everybody whose data was deleted. No account has this id. */
val DELETED_USER = UUID(0, 0)

// --- course ---

data class CourseChangeEvent(val courseId: UUID, val operation: CrudOperation) : DomainEvent

data class ChapterChangeEvent(val chapterIds: List<UUID>, val operation: CrudOperation) : DomainEvent

data class UserCourseMembershipChangedEvent(
    val userId: UUID,
    val courseId: UUID,
    val previousRole: UserRoleInCourse?,
    val newRole: UserRoleInCourse?,
) : DomainEvent

// --- content ---

data class ContentChangeEvent(val contentIds: List<UUID>, val operation: CrudOperation) : DomainEvent

data class ItemChangeEvent(val itemId: UUID, val operation: CrudOperation) : DomainEvent

data class SkillEntityChangedEvent(
    val skillId: UUID,
    val skillName: String,
    val skillCategory: String,
    val operation: CrudOperation,
) : DomainEvent

/** Published by the content module once it has stored the progress reported by a [ContentProgressedEvent]. */
data class UserProgressUpdatedEvent(
    val sequenceNo: Long,
    val userId: UUID,
    val contentId: UUID,
    val chapterId: UUID,
    val courseId: UUID,
    val attempt: Int,
    val success: Boolean,
    val correctness: Double,
    val hintsUsed: Int,
    val timeToComplete: Int?,
    val responses: List<ItemResponse>,
    val mediaType: MediaType?,
    /** The content was due for repetition when the user started this attempt. */
    val wasDueForReview: Boolean = false,
) : DomainEvent

data class ItemResponse(
    val itemId: UUID,
    /** 0.0 to 1.0. */
    val response: Float,
    val skillIds: List<UUID>,
    val levelsOfBloomsTaxonomy: List<BloomLevel>,
    /** See [ContentProgressedEvent.Response]. */
    val wasDue: Boolean = true,
)

data class StageCompletedEvent(val courseId: UUID, val chapterId: UUID, val stageId: UUID, val userId: UUID) : DomainEvent

data class ChapterCompletedEvent(val courseId: UUID, val chapterId: UUID, val userId: UUID) : DomainEvent

data class CourseCompletedEvent(val courseId: UUID, val userId: UUID) : DomainEvent

// --- any module whose contents users work on ---

/** A user finished working on a content once: a quiz round, a flashcard session, a graded result, a watched video. */
data class ContentProgressedEvent(
    val userId: UUID,
    val contentId: UUID,
    val success: Boolean,
    /** 0.0 to 1.0. */
    val correctness: Double,
    val hintsUsed: Int = 0,
    val timeToComplete: Int? = null,
    val responses: List<Response> = emptyList(),
    val mediaType: MediaType? = null,
    val contentType: ContentType = ContentType.OTHER,
    /** Same on every delivery of this event, so that a listener can recognise a repetition. */
    val eventId: UUID = UUID.randomUUID(),
) : DomainEvent {
    enum class ContentType { ASSIGNMENT, QUIZ, FLASHCARDS, SUBMISSION, PROGRAMMING, OTHER }

    /** [wasDue] is false for a flashcard that was learned again before its time: that is practice and earns nothing. */
    data class Response(val itemId: UUID, val response: Float, val wasDue: Boolean = true)
}

/** The text of an assessment changed, so search and links have to be refreshed. */
data class AssessmentContentMutatedEvent(
    val courseId: UUID,
    val assessmentId: UUID,
    val assessmentType: AssessmentType,
    val taskInformationList: List<TaskInformation>,
    /** All media records embedded in its texts, hints and solutions included. Whoever may work on the assessment may open them. */
    val embeddedMediaRecordIds: Set<UUID> = emptySet(),
    /** The newest event counts, in whatever order they arrive. */
    val publishedAt: OffsetDateTime = OffsetDateTime.now(),
) : DomainEvent {
    data class TaskInformation(
        val taskId: UUID,
        /** Shown to students in search results: never contains answers, hints or flashcard backs. */
        val publicText: String,
    )
}

// --- media, forum, submissions ---

data class MediaRecordFileCreatedEvent(val mediaRecordId: UUID) : DomainEvent

data class MediaRecordDeletedEvent(val mediaRecordId: UUID) : DomainEvent

data class ContentMediaRecordLinksSetEvent(val contentId: UUID, val mediaRecordIds: List<UUID>) : DomainEvent

data class MediaRecordInfoEvent(
    val mediaRecordId: UUID,
    val mediaType: MediaType,
    val durationSeconds: Float?,
    val pageCount: Int?,
) : DomainEvent

data class MediaRecordWorkedOnEvent(val userId: UUID, val mediaRecordId: UUID, val wasAlreadyWorkedOn: Boolean) : DomainEvent

data class ForumActivityEvent(
    val userId: UUID,
    val forumId: UUID,
    val courseId: UUID,
    val activity: ForumActivity,
    /** Same on every delivery of this event, so that a listener can recognise a repetition. */
    val eventId: UUID = UUID.randomUUID(),
) : DomainEvent

data class SubmissionCompletedEvent(val userId: UUID, val submissionId: UUID) : DomainEvent

// --- assignment, programming ---

data class StudentCodeSubmittedEvent(
    val studentId: UUID,
    val assignmentId: UUID,
    val courseId: UUID,
    val repositoryUrl: String,
    val commitSha: String,
    val commitTimestamp: OffsetDateTime?,
    val files: Map<String, String>,
    val branch: String?,
) : DomainEvent

// --- skill levels, gamification ---

data class UserSkillLevelChangedEvent(
    val userId: UUID,
    val skillId: UUID,
    val bloomLevel: BloomLevel,
    val newValue: Float,
    val oldValue: Float,
) : DomainEvent

data class AchievementCompletedEvent(val courseId: UUID?, val userId: UUID, val achievementId: UUID) : DomainEvent

// --- ai ---

/** Without the question: events are kept until every listener is done, and nobody else may read a chat. */
data class AskedTutorAQuestionEvent(
    val userId: UUID,
    val courseId: UUID?,
    val category: TutorCategory,
    /** Same on every delivery of this event, so that a listener can recognise a repetition. */
    val eventId: UUID = UUID.randomUUID(),
) : DomainEvent

// --- notification ---

/** Asks the notification module to notify [userIds], or all members of [courseId] if the list is empty. */
data class NotificationEvent(
    val courseId: UUID?,
    val userIds: List<UUID>,
    val serverSource: ServerSource,
    /** Short and in sentence case, with the name of the object: "New quiz: Kinds of requirements". */
    val title: String,
    val link: String?,
    /** What the title does not say yet; empty if there is nothing to add. */
    val message: String,
    val timestamp: OffsetDateTime = OffsetDateTime.now(),
    /** Same on every delivery of this event, so that a listener can recognise a repetition. */
    val eventId: UUID = UUID.randomUUID(),
    /** The post or content it is about. When that goes, [NotificationsWithdrawnEvent] takes the notification away. */
    val objectId: UUID? = null,
    /** Unread ones with the same key and source are shown as one, with the title of the newest and the link of the oldest. */
    val mergeKey: UUID? = null,
    /** The title if several are shown as one; "#" stands for their number. */
    val mergedTitle: String? = null,
    /** Sent instead to those of its users who do not get this one, because they or an administrator have switched it off. */
    val otherwise: NotificationEvent? = null,
) : DomainEvent

/**
 * What the notifications about [objectIds] say is not true any more, so they disappear, read or not: for [userIds], or for
 * everybody if it is null. Also those that were published before this and arrive later.
 */
data class NotificationsWithdrawnEvent(
    val objectIds: List<UUID>,
    val userIds: List<UUID>? = null,
    val timestamp: OffsetDateTime = OffsetDateTime.now(),
) : DomainEvent
