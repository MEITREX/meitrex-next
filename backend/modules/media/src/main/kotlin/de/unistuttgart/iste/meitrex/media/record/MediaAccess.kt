package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecord
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.media.isPerson
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.UserFacingException
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse

class NoAccessToMediaRecordException : RuntimeException("User has no access to the media record."), UserFacingException

/** The creator, and members of any course of the record. This is about its name; who gets the file is in [MediaRecordService.openable]. */
fun LoggedInUser.mayView(record: MediaRecord): Boolean =
    isSuperUser || isPerson(record.creatorId) || record.courseIds.any { hasAccessToCourse(it) }

/** Whether the user may use the record in another place: administrators of any of its courses; the creator while it is in none. */
fun LoggedInUser.mayShare(record: MediaRecord): Boolean = isSuperUser ||
    if (record.courseIds.isEmpty()) isPerson(record.creatorId)
    else record.courseIds.any { hasAccessToCourse(it, UserRoleInCourse.ADMINISTRATOR) }

fun LoggedInUser.requireView(record: MediaRecord) {
    if (!mayView(record)) throw NoAccessToMediaRecordException()
}

fun LoggedInUser.requireShare(record: MediaRecord) {
    if (!mayShare(record)) throw NoAccessToMediaRecordException()
}

/** To rename, replace or delete a record, which every course notices, one must be an administrator of all of them. */
fun LoggedInUser.requireManage(record: MediaRecord) {
    requireShare(record)
    if (isSuperUser || record.courseIds.all { hasAccessToCourse(it, UserRoleInCourse.ADMINISTRATOR) }) return
    throw InvalidInputException(
        "Another course uses this file too, so only an administrator of all its courses can change or delete it. " +
            "You can remove it from your course, or upload a file of your own.",
        "USED_IN_OTHER_COURSE",
    )
}
