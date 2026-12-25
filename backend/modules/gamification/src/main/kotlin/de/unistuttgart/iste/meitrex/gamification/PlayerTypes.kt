package de.unistuttgart.iste.meitrex.gamification

import de.unistuttgart.iste.meitrex.contracts.event.HexadPlayerType
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.gamification.GamificationApi
import de.unistuttgart.iste.meitrex.generated.dto.HexadStatement
import de.unistuttgart.iste.meitrex.generated.dto.PlayerAnswerInput
import de.unistuttgart.iste.meitrex.generated.dto.PlayerHexadScore
import de.unistuttgart.iste.meitrex.generated.dto.PlayerType
import de.unistuttgart.iste.meitrex.generated.dto.PlayerTypeScore
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.MapKeyColumn
import jakarta.persistence.MapKeyEnumerated
import jakarta.persistence.Table
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Result of the survey after the Hexad model of gamification user types. */
@Entity
@Table(name = "player_type", schema = "gamification")
class PlayerTypeEntity(
    @Id
    @Column(name = "user_id")
    override val id: UUID,
    /** The user has skipped the survey and may still answer it. */
    var skipped: Boolean,
) : WithId<UUID> {
    @ElementCollection
    @CollectionTable(name = "player_type_score", schema = "gamification", joinColumns = [JoinColumn(name = "user_id")])
    @MapKeyColumn(name = "type")
    @MapKeyEnumerated(EnumType.STRING)
    @Column(name = "percentage")
    val percentages: MutableMap<PlayerType, Double> = mutableMapOf()
}

interface PlayerTypeRepository : MeitrexRepository<PlayerTypeEntity, UUID>

@Service
@Transactional
class PlayerTypeService(
    private val repository: PlayerTypeRepository,
    private val players: Players,
    private val recommendations: RecommendationService,
    private val features: Features,
    private val events: DomainEvents,
) : GamificationApi {
    @Transactional(readOnly = true)
    override fun playerTypes(userId: UUID): Set<HexadPlayerType> =
        find(userId)?.takeUnless { it.skipped }?.let { strongest(it.percentages) }.orEmpty()

    /** Users without a result get what users who skip the survey get. */
    @Transactional(readOnly = true)
    fun score(userId: UUID): PlayerHexadScore = find(userId)?.toDto() ?: toDto(true, UNDECIDED)

    /** Whether the user need not be asked to take the survey: they have been, or it is off for them. */
    @Transactional(readOnly = true)
    fun hasScore(userId: UUID): Boolean = !features.isOnFor(userId, Feature.PLAYER_TYPES) || repository.existsById(userId)

    private fun find(userId: UUID): PlayerTypeEntity? =
        if (features.isOnFor(userId, Feature.PLAYER_TYPES)) repository.findById(userId).orElse(null) else null

    /**
     * New answers replace earlier ones. No answers mean that the user skips the survey. That is always possible, but changes nothing
     * if there is nothing to skip.
     */
    fun evaluate(userId: UUID, input: PlayerAnswerInput): PlayerHexadScore {
        val skipped = input.answers.isEmpty()
        if (skipped && !features.isOnFor(userId, Feature.PLAYER_TYPES)) return score(userId)
        features.require(userId, Feature.PLAYER_TYPES)
        players.lock(userId)
        val existing = repository.findById(userId).orElse(null)
        if (skipped && existing?.skipped == false) return existing.toDto()
        val result = existing ?: PlayerTypeEntity(userId, skipped)
        result.skipped = skipped
        result.percentages.putAll(if (skipped) UNDECIDED else hexadScores(input))
        repository.save(result)
        recommendations.reset(userId)
        if (skipped && input.noNotification != true) {
            events.publish(
                NotificationEvent(
                    courseId = null,
                    userIds = listOf(userId),
                    serverSource = ServerSource.GAMIFICATION,
                    title = "Answer the player type survey",
                    link = "/?resumeSurvey=1",
                    message = "Until you answer it, all player types count the same for you.",
                ),
            )
        }
        return result.toDto()
    }

    private fun PlayerTypeEntity.toDto() = toDto(skipped, percentages)

    private fun toDto(skipped: Boolean, percentages: Map<PlayerType, Double>) =
        PlayerHexadScore(skipped, PlayerType.entries.map { PlayerTypeScore(it, percentages[it] ?: 0.0) })

    private companion object {
        /** As if every answer had been "neither agree nor disagree". */
        val UNDECIDED = PlayerType.entries.associateWith { 50.0 }
    }
}

/** The types with the highest value, unless there are more than two: then the survey does not say what the user is like. */
fun strongest(percentages: Map<PlayerType, Double>): Set<HexadPlayerType> {
    val highest = percentages.values.maxOrNull()
    return percentages.filterValues { it == highest }.keys.map { HexadPlayerType.valueOf(it.name) }.toSet().takeIf { it.size <= 2 }.orEmpty()
}

private val AGREEMENT = 1..7

private val HexadStatement.type get() = PlayerType.valueOf(name.substringBeforeLast('_'))

/** For each type the mean agreement with its two statements, from 0 (strongly disagree) to 100 (strongly agree). */
fun hexadScores(input: PlayerAnswerInput): Map<PlayerType, Double> {
    if (input.answers.map { it.statement }.sorted() != HexadStatement.entries) {
        throw InvalidInputException("The survey needs exactly one answer to each of its ${HexadStatement.entries.size} statements.")
    }
    if (input.answers.any { it.agreement !in AGREEMENT }) {
        throw InvalidInputException("Answers go from ${AGREEMENT.first} to ${AGREEMENT.last}.")
    }
    return input.answers.groupBy({ it.statement.type }, { it.agreement })
        .mapValues { (_, agreement) -> (agreement.average() - AGREEMENT.first) / (AGREEMENT.last - AGREEMENT.first) * 100 }
}
