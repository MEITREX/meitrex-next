package de.unistuttgart.iste.meitrex.flashcard

import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.AttributeConverter
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Converter
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.LockModeType
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnTransformer
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.io.Serializable
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

@Entity
@Table(schema = "flashcard", name = "flashcard_set")
class FlashcardSetEntity(
    @Id
    @Column(name = "assessment_id")
    override val id: UUID,
    val courseId: UUID,
) : WithId<UUID> {
    @OneToMany(mappedBy = "set", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("position")
    val flashcards: MutableList<FlashcardEntity> = mutableListOf()
}

@Entity
@Table(schema = "flashcard", name = "flashcard")
class FlashcardEntity(
    @Id
    @Column(name = "item_id")
    override val id: UUID,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "set_id")
    val set: FlashcardSetEntity,
    val position: Int,
    @Convert(converter = SidesConverter::class)
    @Column(columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    var sides: Sides,
) : WithId<UUID>

data class Side(val label: String, val text: Any, val question: Boolean, val answer: Boolean)

/** The sides of a card; a type of its own, so that Hibernate does not take it for a collection. */
data class Sides(val list: List<Side>)

@Converter
class SidesConverter : AttributeConverter<Sides, String> {
    override fun convertToDatabaseColumn(sides: Sides): String = json.writeValueAsString(sides.list)
    override fun convertToEntityAttribute(column: String) = Sides(json.readValue(column))

    private companion object {
        val json = jacksonObjectMapper()
    }
}

@Embeddable
data class CardAndUser(val flashcardId: UUID, val userId: UUID) : Serializable

/** What a user knows of one card. It exists once the user has learned the card for the first time. */
@Entity
@Table(schema = "flashcard", name = "flashcard_progress")
class FlashcardProgressEntity(
    @EmbeddedId
    override val id: CardAndUser,
    var lastLearned: OffsetDateTime,
    var lastSuccessful: Boolean,
    var learningInterval: Int,
    var nextLearn: OffsetDateTime,
    /** The [SetProgressEntity.round] in which the card was last learned. */
    var round: Int,
    /** Whether it was new or due at least once when it was learned in that round. */
    var wasDue: Boolean,
) : WithId<CardAndUser>

@Embeddable
data class SetAndUser(val setId: UUID, val userId: UUID) : Serializable

/** A round ends when the user has learned every card of the set since the last round ended. */
@Entity
@Table(schema = "flashcard", name = "flashcard_set_progress")
class SetProgressEntity(
    @EmbeddedId
    override val id: SetAndUser,
    var round: Int,
    /** The day on which a round was last finished, and how many on that day. */
    var day: LocalDate,
    var roundsOfDay: Int,
) : WithId<SetAndUser> {
    /** Returns how many rounds of today are finished with this one. */
    fun finishRound(today: LocalDate): Int {
        round++
        roundsOfDay = if (day == today) roundsOfDay + 1 else 1
        day = today
        return roundsOfDay
    }
}

interface FlashcardSetRepository : MeitrexRepository<FlashcardSetEntity, UUID> {
    /** Serialises changes to one set, because several fields of one `mutateFlashcardSet` may run at the same time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from FlashcardSetEntity s where s.id = :id")
    fun findLocked(id: UUID): FlashcardSetEntity?

    /** One statement, so that it may run twice at the same time; the database deletes what belongs to the sets. */
    @Modifying
    @Query("delete from FlashcardSetEntity s where s.id in :ids")
    fun deleteByIds(ids: Collection<UUID>)
}

interface FlashcardRepository : MeitrexRepository<FlashcardEntity, UUID> {
    /** Cards nobody has learned yet are not due: they are new. */
    @Query(
        """select c from FlashcardEntity c join FlashcardProgressEntity p on p.id.flashcardId = c.id
           where c.set.courseId = :courseId and p.id.userId = :userId and p.nextLearn < :now
           order by c.set.id, c.position""",
    )
    fun findDue(courseId: UUID, userId: UUID, now: OffsetDateTime): List<FlashcardEntity>
}

interface FlashcardProgressRepository : MeitrexRepository<FlashcardProgressEntity, CardAndUser> {
    @Query("select p from FlashcardProgressEntity p where p.id.userId = :userId and p.id.flashcardId in :flashcardIds")
    fun findOfUser(userId: UUID, flashcardIds: Collection<UUID>): List<FlashcardProgressEntity>
}

interface SetProgressRepository : MeitrexRepository<SetProgressEntity, SetAndUser> {
    @Modifying
    @Query(
        "insert into flashcard.flashcard_set_progress (set_id, user_id, round) values (:setId, :userId, 1) on conflict do nothing",
        nativeQuery = true,
    )
    fun createIfMissing(setId: UUID, userId: UUID)

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from SetProgressEntity p where p.id = :id")
    fun getLocked(id: SetAndUser): SetProgressEntity
}
