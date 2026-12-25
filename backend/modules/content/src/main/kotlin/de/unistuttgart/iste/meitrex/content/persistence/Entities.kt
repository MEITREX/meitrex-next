package de.unistuttgart.iste.meitrex.content.persistence

import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.SkillType
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.CascadeType
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import java.time.OffsetDateTime
import java.util.UUID

/** Media content or the content-side half of an assessment, told apart by [type]. */
@Entity
@Table(name = "content", schema = "content")
class ContentEntity(
    @Enumerated(EnumType.STRING)
    val type: ContentType,
    val courseId: UUID,
    var chapterId: UUID,
    var name: String,
    var suggestedDate: OffsetDateTime,
    var rewardPoints: Int,
    var tags: List<String> = emptyList(),
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override var id: UUID? = null

    // assessments only
    var skillPoints: Int = 0

    @Enumerated(EnumType.STRING)
    var skillTypes: List<SkillType> = emptyList()
    var initialLearningInterval: Int? = null

    @OneToMany(mappedBy = "content", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("position")
    val items: MutableList<ItemEntity> = mutableListOf()

    @ManyToOne(fetch = FetchType.LAZY)
    var stage: StageEntity? = null
    var stagePosition: Int = 0
    var requiredInStage: Boolean = false

    /** Optional contents, and contents outside of any stage, are not required. */
    val required: Boolean get() = stage != null && requiredInStage
}

@Entity
@Table(name = "item", schema = "content")
class ItemEntity(
    @ManyToOne(fetch = FetchType.LAZY)
    val content: ContentEntity,
    var position: Int,
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override var id: UUID? = null

    @Enumerated(EnumType.STRING)
    var bloomLevels: List<BloomLevel> = emptyList()

    @ManyToMany
    @JoinTable(
        name = "item_skill",
        schema = "content",
        joinColumns = [JoinColumn(name = "item_id")],
        inverseJoinColumns = [JoinColumn(name = "skill_id")],
    )
    @OrderBy("name")
    var skills: MutableSet<SkillEntity> = mutableSetOf()
}

/** Shared by all items of one course. */
@Entity
@Table(name = "skill", schema = "content")
class SkillEntity(
    val courseId: UUID,
    val name: String,
    val category: String,
    val custom: Boolean,
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override var id: UUID? = null
}

@Entity
@Table(name = "section", schema = "content")
class SectionEntity(
    val courseId: UUID,
    val chapterId: UUID,
    var name: String,
    var position: Int,
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override var id: UUID? = null

    @OneToMany(mappedBy = "section", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("position")
    val stages: MutableList<StageEntity> = mutableListOf()
}

@Entity
@Table(name = "stage", schema = "content")
class StageEntity(
    @ManyToOne(fetch = FetchType.LAZY)
    val section: SectionEntity,
    var position: Int,
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override var id: UUID? = null

    @OneToMany(mappedBy = "stage")
    @OrderBy("stagePosition, id")
    val contents: MutableList<ContentEntity> = mutableListOf()
}

@Embeddable
data class ProgressId(val userId: UUID, val contentId: UUID)

/** Where a user stands with a content. There is no row until the user has worked on it. */
@Entity
@Table(name = "progress", schema = "content")
class ProgressEntity(@EmbeddedId override val id: ProgressId) : WithId<ProgressId> {
    /** Null until the user worked on the content while it had a learning interval. */
    var learningInterval: Int? = null
    var attempts: Int = 0

    /** The last success; null means the content is not learned. */
    var lastLearnedAt: OffsetDateTime? = null
}

/** Its id also numbers the resulting `UserProgressUpdatedEvent`. */
@Entity
@Table(name = "progress_log", schema = "content")
class ProgressLogEntity(
    val eventId: UUID,
    val userId: UUID,
    val contentId: UUID,
    val loggedAt: OffsetDateTime,
    val success: Boolean,
    val correctness: Double,
    val hintsUsed: Int,
    val timeToComplete: Int?,
) : WithId<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override var id: Long? = null
}
