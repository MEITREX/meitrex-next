package de.unistuttgart.iste.meitrex.media

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import java.util.UUID

/** Whether this user is the author, creator or uploader [id]. Nobody is [DELETED_USER], whose things belong to no one. */
fun LoggedInUser.isPerson(id: UUID): Boolean = this.id == id && id != DELETED_USER

/** Somebody who has joined the course again since the event was sent finds everything as it was. */
fun CourseApi.hasJoinedAgain(event: UserDataDeletionEvent): Boolean =
    event.courseId != null && membershipsOfUser(event.userId).any { it.courseId == event.courseId }
