package de.unistuttgart.iste.meitrex.course.persistence

import de.unistuttgart.iste.meitrex.generated.dto.ChapterFilter
import de.unistuttgart.iste.meitrex.generated.dto.CourseFilter
import de.unistuttgart.iste.meitrex.generated.dto.SortDirection
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.util.sortOf
import de.unistuttgart.iste.meitrex.platform.util.toSpecification
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import java.util.UUID

val COURSE_SORT_FIELDS = setOf("id", "title", "description", "startDate", "endDate", "published", "startYear", "yearDivision")
val CHAPTER_SORT_FIELDS =
    setOf("id", "title", "description", "number", "startDate", "endDate", "suggestedStartDate", "suggestedEndDate")

/** Ends with the id, so that pages neither repeat nor miss elements. */
fun checkedSort(allowed: Set<String>, default: String, fields: List<String>?, directions: List<SortDirection>?): Sort {
    val unknown = fields.orEmpty() - allowed
    if (unknown.isNotEmpty()) {
        throw InvalidInputException("Cannot sort by ${unknown.joinToString()}. Possible fields: ${allowed.joinToString()}.")
    }
    val sort = if (fields.isNullOrEmpty()) Sort.by(default) else sortOf(fields, directions)
    return if (sort.getOrderFor("id") == null) sort.and(Sort.by("id")) else sort
}

fun chaptersOf(courseIds: Collection<UUID>) = Specification<ChapterEntity> { root, _, _ ->
    root.get<CourseEntity>("course").get<UUID>("id").`in`(courseIds)
}

/** Published courses and those in [memberOf]. */
fun publishedOrIn(memberOf: Collection<UUID>) = Specification<CourseEntity> { root, _, cb ->
    val published = cb.isTrue(root.get("published"))
    if (memberOf.isEmpty()) published else cb.or(published, root.get<UUID>("id").`in`(memberOf))
}

fun CourseFilter.toSpecification(): Specification<CourseEntity> = combine(
    listOfNotNull(
        title?.toSpecification("title"),
        description?.toSpecification("description"),
        startDate?.toSpecification("startDate"),
        endDate?.toSpecification("endDate"),
        published?.let { value -> Specification { root, _, cb -> cb.equal(root.get<Boolean>("published"), value) } },
        not?.let { Specification.not(it.toSpecification()) },
    ) + and.orEmpty().map { it.toSpecification() },
    or.orEmpty().map { it.toSpecification() },
)

fun ChapterFilter.toSpecification(): Specification<ChapterEntity> = combine(
    listOfNotNull(
        title?.toSpecification("title"),
        description?.toSpecification("description"),
        number?.toSpecification("number"),
        startDate?.toSpecification("startDate"),
        endDate?.toSpecification("endDate"),
        suggestedStartDate?.toSpecification("suggestedStartDate"),
        suggestedEndDate?.toSpecification("suggestedEndDate"),
        not?.let { Specification.not(it.toSpecification()) },
    ) + and.orEmpty().map { it.toSpecification() },
    or.orEmpty().map { it.toSpecification() },
)

/** All of [required], or any of [alternatives]. */
private fun <T : Any> combine(required: List<Specification<T>>, alternatives: List<Specification<T>>): Specification<T> = when {
    alternatives.isEmpty() -> Specification.allOf(required)
    required.isEmpty() -> Specification.anyOf(alternatives)
    else -> Specification.allOf(required).or(Specification.anyOf(alternatives))
}
