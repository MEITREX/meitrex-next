package de.unistuttgart.iste.meitrex.notification

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.NotificationData
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.platform.error.MissingGlobalPermissionsException
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.stereotype.Controller
import reactor.core.publisher.Flux
import java.util.UUID

/** Notifications are private: not even super users read those of others. */
@Controller
class NotificationController(private val repository: NotificationRepository, private val live: LiveNotifications) {
    @QueryMapping
    fun notifications(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): List<NotificationData> =
        repository.findByUser(currentUser.requireToBe(userId))

    @QueryMapping
    fun countUnread(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): Int =
        repository.countUnread(currentUser.requireToBe(userId))

    @SchemaMapping(typeName = "UserInfo", field = "notifications")
    fun notificationsOfUser(user: UserInfo, @ContextValue currentUser: LoggedInUser): List<NotificationData> =
        notifications(user.id, currentUser)

    @SchemaMapping(typeName = "UserInfo", field = "notificationUnreadCount")
    fun unreadCountOfUser(user: UserInfo, @ContextValue currentUser: LoggedInUser): Int = countUnread(user.id, currentUser)

    @MutationMapping
    fun markAllRead(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): Int =
        repository.markAllRead(currentUser.requireToBe(userId))

    @MutationMapping
    fun markOneRead(@Argument userId: UUID, @Argument notificationId: UUID, @ContextValue currentUser: LoggedInUser): Int =
        repository.markRead(currentUser.requireToBe(userId), notificationId)

    @MutationMapping
    fun deleteAllNotifications(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): Int =
        repository.deleteAll(currentUser.requireToBe(userId))

    @MutationMapping
    fun deleteOneNotification(@Argument userId: UUID, @Argument notificationId: UUID, @ContextValue currentUser: LoggedInUser): Int =
        repository.delete(currentUser.requireToBe(userId), notificationId)

    @SubscriptionMapping
    fun notificationAdded(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser): Flux<NotificationData> =
        live.stream(currentUser.requireToBe(userId))

    private fun LoggedInUser.requireToBe(userId: UUID): UUID = if (id == userId) id else throw MissingGlobalPermissionsException()
}
