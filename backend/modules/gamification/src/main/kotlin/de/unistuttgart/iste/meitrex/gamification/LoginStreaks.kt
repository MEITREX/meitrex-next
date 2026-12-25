package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.util.UUID

/** On how many days in a row, up to [lastDay], the user has opened the course. */
@Entity
@Table(name = "login_streak", schema = "gamification")
class LoginStreakEntity(
    val userId: UUID,
    val courseId: UUID,
    var days: Int,
    var lastDay: LocalDate,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID>

interface LoginStreakRepository : MeitrexRepository<LoginStreakEntity, UUID> {
    fun findByUserIdAndCourseId(userId: UUID, courseId: UUID): LoginStreakEntity?
}

@Service
@Transactional
class LoginStreakService(
    private val repository: LoginStreakRepository,
    private val players: Players,
    private val goals: GoalService,
    private val features: Features,
) {
    fun login(userId: UUID, courseId: UUID) {
        features.require(userId, Feature.LOGIN_STREAKS, courseId)
        val player = players.lock(userId)
        val today = LocalDate.now()
        val streak = repository.findByUserIdAndCourseId(userId, courseId)
            ?: repository.save(LoginStreakEntity(userId, courseId, 1, today))
        streak.days = when (streak.lastDay) {
            today -> streak.days
            today.minusDays(1) -> streak.days + 1
            else -> 1
        }
        streak.lastDay = today
        goals.record(player, courseId, Activity(GoalType.LOGIN_STREAK, total = streak.days))
    }
}
