package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.contracts.user.displayName
import de.unistuttgart.iste.meitrex.generated.dto.Leaderboard
import de.unistuttgart.iste.meitrex.generated.dto.Period
import de.unistuttgart.iste.meitrex.generated.dto.UserScore
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToLong

/** What a user has scored in a course since [startDate]. A leaderboard is nothing but the scores of one start date. */
@Entity
@Table(name = "leaderboard_score", schema = "gamification")
class LeaderboardScoreEntity(
    val courseId: UUID,
    @Enumerated(EnumType.STRING)
    val period: Period,
    val startDate: LocalDate,
    val userId: UUID,
    var score: Double,
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override val id: UUID? = null,
) : WithId<UUID>

interface LeaderboardScoreRepository : MeitrexRepository<LeaderboardScoreEntity, UUID> {
    fun findByCourseIdAndPeriodAndStartDateAndUserId(courseId: UUID, period: Period, startDate: LocalDate, userId: UUID): LeaderboardScoreEntity?

    fun findByCourseIdAndPeriodAndStartDateGreaterThanEqual(courseId: UUID, period: Period, startDate: LocalDate): List<LeaderboardScoreEntity>

    /** Whether another user has a score with [from] <= score < [until]. */
    fun existsByCourseIdAndPeriodAndStartDateAndUserIdNotAndScoreGreaterThanEqualAndScoreLessThan(
        courseId: UUID, period: Period, startDate: LocalDate, userId: UUID, from: Double, until: Double,
    ): Boolean

    fun existsByCourseIdAndPeriodAndStartDateAndScoreGreaterThan(courseId: UUID, period: Period, startDate: LocalDate, score: Double): Boolean
}

/** First day of the period [day] is in. All-time leaderboards share one fixed date. */
fun Period.startDate(day: LocalDate): LocalDate = when (this) {
    Period.WEEKLY -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    Period.MONTHLY -> day.withDayOfMonth(1)
    Period.ALL_TIME -> LocalDate.EPOCH
}

/** The first [attempt], number 1, gives all points; every further one is worth less. */
fun leaderboardPoints(correctness: Double, attempt: Int, points: Int, decay: Double): Double =
    (points * correctness * 2.0.pow(-decay * (attempt - 1))).roundToLong().toDouble()

@Service
@Transactional
class LeaderboardService(
    private val repository: LeaderboardScoreRepository,
    private val levels: LevelService,
    private val courses: CourseApi,
    private val users: UserApi,
    private val features: Features,
    private val settings: SettingsService,
) {
    private fun periods(courseId: UUID): Set<Period> =
        if (features.isOn(Feature.LEADERBOARDS, courseId)) settings.get(LEADERBOARD_PERIODS, courseId) else emptySet()

    /** The leaderboards starting on [from] or later, oldest first; the current one is there even if nobody has scored yet. */
    @Transactional(readOnly = true)
    fun find(courseId: UUID, from: LocalDate, period: Period): List<Leaderboard> {
        if (period !in periods(courseId)) return emptyList()
        val earliest = if (period == Period.ALL_TIME) LocalDate.EPOCH else from
        val scores = repository.findByCourseIdAndPeriodAndStartDateGreaterThanEqual(courseId, period, earliest)
        // who has left the course or switched gamification off for themselves is not shown to others
        val members = courses.membershipsInCourse(courseId).map { it.userId }.toSet() intersect scores.map { it.userId }.toSet()
        val shown = (members - features.optedOut(members)).toList()
        val names = if (shown.isEmpty()) emptyMap() else shown.zip(users.publicUserInfos(shown)).associate { (id, info) -> id to info?.displayName }
        val usersById = levels.users(names)
        val course = courses.courseById(courseId)
        val current = listOf(period.startDate(LocalDate.now())).filter { it >= earliest }
        return (scores.map { it.startDate } + current).distinct().sorted().map { start ->
            Leaderboard(
                id = derivedId("leaderboard", courseId, period, start).toString(),
                title = "${course.title} - $period" + if (period == Period.ALL_TIME) "" else " - $start",
                startDate = if (period == Period.ALL_TIME) course.startDate.onServerClock().toLocalDate() else start,
                period = period,
                userScores = scores.filter { it.startDate == start && it.userId in usersById }.sortedByDescending { it.score }
                    .map { UserScore(it.id.toString(), it.score, usersById[it.userId]) },
            )
        }
    }

    /** Adds the points for a result. True if the user has overtaken somebody. */
    fun add(userId: UUID, courseId: UUID, correctness: Double, attempt: Int): Boolean {
        val points = leaderboardPoints(correctness, attempt, settings.get(LEADERBOARD_POINTS), settings.get(LEADERBOARD_ATTEMPT_DECAY))
        val overtaken = periods(courseId).map { period ->
            val start = period.startDate(LocalDate.now())
            val entry = repository.findByCourseIdAndPeriodAndStartDateAndUserId(courseId, period, start, userId)
            if (entry == null) {
                repository.save(LeaderboardScoreEntity(courseId, period, start, userId, points))
                false
            } else {
                val before = entry.score
                entry.score += points
                repository.existsByCourseIdAndPeriodAndStartDateAndUserIdNotAndScoreGreaterThanEqualAndScoreLessThan(
                    courseId, period, start, userId, before, entry.score,
                )
            }
        }
        return overtaken.any { it }
    }

    /** False for a user who is on no leaderboard yet. */
    @Transactional(readOnly = true)
    fun isFirstEverywhere(userId: UUID, courseId: UUID): Boolean {
        val entries = periods(courseId).mapNotNull {
            repository.findByCourseIdAndPeriodAndStartDateAndUserId(courseId, it, it.startDate(LocalDate.now()), userId)
        }
        return entries.isNotEmpty() && entries.none {
            repository.existsByCourseIdAndPeriodAndStartDateAndScoreGreaterThan(courseId, it.period, it.startDate, it.score)
        }
    }
}
