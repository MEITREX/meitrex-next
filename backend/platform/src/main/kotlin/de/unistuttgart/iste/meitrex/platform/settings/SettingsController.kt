package de.unistuttgart.iste.meitrex.platform.settings

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.AdminSetting
import de.unistuttgart.iste.meitrex.generated.dto.PublicSetting
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireGlobalPermission
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import java.util.UUID

@Controller
class SettingsController(private val service: SettingsService, private val computed: List<ComputedPublicSetting>) {
    @QueryMapping
    fun adminSettings(@Argument courseId: UUID?, @ContextValue currentUser: LoggedInUser): List<AdminSetting> {
        currentUser.requireAdministration(courseId)
        return service.all.filter { courseId == null || it.overridableInCourse }.map { it.toDto(courseId) }
    }

    @QueryMapping
    fun publicSettings(@Argument courseId: UUID?, @ContextValue currentUser: LoggedInUser): List<PublicSetting> {
        courseId?.let { currentUser.requireAccessToCourse(it) }
        return service.all.filter { it.public }.map { PublicSetting(it.key, it.current(courseId)) } +
            computed.map { PublicSetting(it.key, it.value(courseId)) }
    }

    @MutationMapping
    fun updateSetting(
        @Argument key: String,
        @Argument value: Any?,
        @Argument courseId: UUID?,
        @ContextValue currentUser: LoggedInUser,
    ): AdminSetting {
        currentUser.requireRightToChange(key, courseId)
        service.set(key, value, courseId)
        return service.find(key).toDto(courseId)
    }

    @MutationMapping
    fun resetSetting(@Argument key: String, @Argument courseId: UUID?, @ContextValue currentUser: LoggedInUser): AdminSetting {
        currentUser.requireRightToChange(key, courseId)
        service.reset(key, courseId)
        return service.find(key).toDto(courseId)
    }

    private fun LoggedInUser.requireAdministration(courseId: UUID?) =
        if (courseId == null) requireGlobalPermission() else requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)

    private fun LoggedInUser.requireRightToChange(key: String, courseId: UUID?) {
        requireAdministration(courseId)
        if (service.find(key).courseValueBySuperUserOnly) requireGlobalPermission()
    }

    private fun <T : Any> Setting<T>.current(courseId: UUID?): Any = write(service.get(this, courseId))

    private fun <T : Any> Setting<T>.toDto(courseId: UUID?) = AdminSetting(
        key = key,
        category = category,
        label = label,
        description = description,
        type = type,
        options = options,
        minimum = (this as? IntSetting)?.range?.first?.toDouble() ?: (this as? DecimalSetting)?.range?.start,
        maximum = (this as? IntSetting)?.range?.last?.takeIf { it != Int.MAX_VALUE }?.toDouble()
            ?: (this as? DecimalSetting)?.range?.endInclusive?.takeIf { it != Double.MAX_VALUE },
        zeroMeansNoLimit = (this as? IntSetting)?.zeroMeansNoLimit ?: false,
        maxLength = (this as? TextSetting)?.maxLength,
        value = current(courseId),
        defaultValue = write(default),
        overridableInCourse = overridableInCourse,
        courseValueBySuperUserOnly = courseValueBySuperUserOnly,
        overriddenInCourse = courseId != null && service.isOverridden(this, courseId),
        globalValue = current(null),
        globalOffWins = (this as? BooleanSetting)?.globalOffWins ?: false,
        pinnedByDeployment = service.isPinned(this),
    )
}
