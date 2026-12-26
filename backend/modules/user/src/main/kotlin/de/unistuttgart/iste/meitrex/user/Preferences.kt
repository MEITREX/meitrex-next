package de.unistuttgart.iste.meitrex.user

import de.unistuttgart.iste.meitrex.generated.dto.Gamification
import de.unistuttgart.iste.meitrex.generated.dto.Notification
import de.unistuttgart.iste.meitrex.generated.dto.Settings
import de.unistuttgart.iste.meitrex.generated.dto.SettingsInput
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.persistence.findAllInOrder
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** What a user has chosen; null means that the default set by the administrator applies. */
@Entity
@Table(name = "preferences", schema = SCHEMA)
class PreferencesEntity(
    @Id override val id: UUID,
    @Enumerated(EnumType.STRING) var gamification: Gamification? = null,
    var notifyGamification: Boolean? = null,
    var notifyLecture: Boolean? = null,
    var notifyMention: Boolean? = null,
    var notifyReply: Boolean? = null,
    var notifyGrade: Boolean? = null,
) : WithId<UUID>

interface PreferencesRepository : MeitrexRepository<PreferencesEntity, UUID>

@Service
@Transactional
class PreferencesService(private val repository: PreferencesRepository, private val settings: SettingsService) {
    /** Result has the order of [userIds]. */
    @Transactional(readOnly = true)
    fun find(userIds: List<UUID>): List<Settings> = repository.findAllInOrder(userIds).map { it.toDto() }

    /** Leaves alone what is null in [input]. */
    fun update(userId: UUID, input: SettingsInput): Settings {
        val preferences = repository.findByIdOrNull(userId) ?: PreferencesEntity(userId)
        input.gamification?.let { preferences.gamification = it }
        input.notification?.run {
            gamification?.let { preferences.notifyGamification = it }
            lecture?.let { preferences.notifyLecture = it }
            mention?.let { preferences.notifyMention = it }
            reply?.let { preferences.notifyReply = it }
            grade?.let { preferences.notifyGrade = it }
        }
        return repository.save(preferences).toDto()
    }

    fun reset(userId: UUID): Settings {
        repository.deleteById(userId)
        return null.toDto()
    }

    private fun PreferencesEntity?.toDto() = Settings(
        gamification = this?.gamification ?: settings.get(DEFAULT_GAMIFICATION),
        notification = Notification(
            gamification = this?.notifyGamification ?: settings.get(DEFAULT_GAMIFICATION_NOTIFICATIONS),
            lecture = this?.notifyLecture ?: settings.get(DEFAULT_LECTURE_NOTIFICATIONS),
            mention = this?.notifyMention ?: settings.get(DEFAULT_MENTION_NOTIFICATIONS),
            reply = this?.notifyReply ?: settings.get(DEFAULT_REPLY_NOTIFICATIONS),
            grade = this?.notifyGrade ?: settings.get(DEFAULT_GRADE_NOTIFICATIONS),
        ),
    )
}
