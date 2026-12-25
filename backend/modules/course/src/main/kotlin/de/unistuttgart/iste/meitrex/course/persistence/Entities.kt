package de.unistuttgart.iste.meitrex.course.persistence

import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.generated.dto.YearDivision
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.io.Serializable
import java.time.OffsetDateTime
import java.util.UUID

@Entity
@Table(schema = "course", name = "course")
class CourseEntity(
    @Column(nullable = false, length = 255)
    var title: String,
    @Column(nullable = false, length = 3000)
    var description: String,
    @Column(nullable = false)
    var startDate: OffsetDateTime,
    @Column(nullable = false)
    var endDate: OffsetDateTime,
    @Column(nullable = false)
    var published: Boolean,
    var startYear: Int?,
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    var yearDivision: YearDivision?,
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override var id: UUID? = null
}

@Entity
@Table(schema = "course", name = "chapter")
class ChapterEntity(
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false)
    var course: CourseEntity,
    @Column(nullable = false, length = 255)
    var title: String,
    @Column(nullable = false, length = 3000)
    var description: String,
    @Column(nullable = false)
    var number: Int,
    @Column(nullable = false)
    var startDate: OffsetDateTime,
    @Column(nullable = false)
    var endDate: OffsetDateTime,
    var suggestedStartDate: OffsetDateTime?,
    var suggestedEndDate: OffsetDateTime?,
    /** Members have been told that the chapter started, or it had started when it was entered. */
    @Column(nullable = false)
    var startAnnounced: Boolean,
) : WithId<UUID> {
    @Id
    @GeneratedValue
    override var id: UUID? = null
}

@Embeddable
data class MembershipId(
    @Column(name = "user_id", nullable = false)
    var userId: UUID,
    @Column(name = "course_id", nullable = false)
    var courseId: UUID,
) : Serializable

/** Rows are created with [MembershipRepository.insertIfAbsent]. */
@Entity
@Table(schema = "course", name = "membership")
class MembershipEntity(
    @EmbeddedId
    override var id: MembershipId,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    var role: UserRoleInCourse,
    /** Null for those who have joined by themselves, or have opened the course since they were added. */
    var addedAs: String?,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", insertable = false, updatable = false)
    var course: CourseEntity,
) : WithId<MembershipId>
