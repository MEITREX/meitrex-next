package de.unistuttgart.iste.meitrex.platform.error

import jakarta.persistence.EntityNotFoundException
import java.util.UUID

/** Its message is written for the user and may be shown to them. */
interface UserFacingException {
    /** Lets the user interface react to one particular error; sent as `extensions.code`. */
    val code: String? get() = null
}

class MeitrexNotFoundException(message: String) : EntityNotFoundException(message), UserFacingException {
    override val code get() = "NOT_FOUND"

    constructor(entityName: String, id: Any?) : this("Resource $entityName with id $id not found")
}

class ResourceAlreadyExistsException(message: String) : RuntimeException(message), UserFacingException {
    constructor(entityName: String, id: Any?) : this("$entityName with id $id already exists.")
}

/** The request is well-formed but breaks a rule; replaces Jakarta's exception where a readable message is needed. */
class InvalidInputException(message: String, override val code: String? = null) : RuntimeException(message), UserFacingException

/** The message leaves [courseId] out: whoever asks may have guessed the id of a content and must not learn where it belongs. */
class NoAccessToCourseException(val courseId: UUID, reason: String? = null) :
    RuntimeException("User has no access to course." + reason?.let { " Reason: $it" }.orEmpty()), UserFacingException {
    override val code get() = "NO_ACCESS"
}

class MissingGlobalPermissionsException : RuntimeException("User is missing the required permissions."), UserFacingException {
    override val code get() = "NO_ACCESS"
}

/** The feature is switched off by an administrator or by the deployment. */
class FeatureDisabledException(feature: String, override val code: String? = "FEATURE_DISABLED") : RuntimeException("$feature is switched off."), UserFacingException

/** The data of the user is being deleted; a token issued before that may still be valid for some minutes. */
class AccountDeletedException : RuntimeException("This account has been deleted."), UserFacingException {
    override val code get() = "ACCOUNT_DELETED"
}

/** The user has used up what an administrator allows. */
class LimitReachedException(message: String, override val code: String? = "LIMIT_REACHED") : RuntimeException(message), UserFacingException
