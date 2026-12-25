package de.unistuttgart.iste.meitrex.platform.util

import de.unistuttgart.iste.meitrex.generated.dto.DateTimeFilter
import de.unistuttgart.iste.meitrex.generated.dto.IntFilter
import de.unistuttgart.iste.meitrex.generated.dto.Pagination
import de.unistuttgart.iste.meitrex.generated.dto.PaginationInfo
import de.unistuttgart.iste.meitrex.generated.dto.SortDirection
import de.unistuttgart.iste.meitrex.generated.dto.StringFilter
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import java.time.OffsetDateTime

/** Without a direction for a field, that field is sorted ascending. */
fun sortOf(fields: List<String>?, directions: List<SortDirection>?): Sort =
    Sort.by(
        fields.orEmpty().mapIndexed { i, field ->
            if (directions?.getOrNull(i) == SortDirection.DESC) Sort.Order.desc(field) else Sort.Order.asc(field)
        },
    )

/** Larger pages, and lists without pagination, end here; `hasNext` tells that there is more. */
const val MAX_PAGE_SIZE = 1000

fun Pagination?.toPageable(sort: Sort = Sort.unsorted()): Pageable =
    PageRequest.of(this?.page ?: 0, (this?.size ?: MAX_PAGE_SIZE).coerceAtMost(MAX_PAGE_SIZE), sort)

fun Page<*>.toPaginationInfo() = PaginationInfo(
    page = number,
    size = size,
    totalElements = totalElements.toInt(),
    totalPages = totalPages,
    hasNext = hasNext(),
)

private fun <T : Any> allOf(vararg parts: Specification<T>?): Specification<T> = Specification.allOf(parts.filterNotNull())

fun <T : Any> StringFilter?.toSpecification(field: String): Specification<T> {
    val filter = this ?: return allOf()
    val ignoreCase = filter.ignoreCase
    return allOf(
        filter.equals?.let { value ->
            Specification { root, _, cb ->
                if (ignoreCase) cb.equal(cb.lower(root.get(field)), value.lowercase()) else cb.equal(root.get<String>(field), value)
            }
        },
        filter.contains?.let { value ->
            val pattern = "%" + value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            Specification { root, _, cb ->
                if (ignoreCase) cb.like(cb.lower(root.get(field)), pattern.lowercase(), '\\') else cb.like(root.get(field), pattern, '\\')
            }
        },
    )
}

fun <T : Any> IntFilter?.toSpecification(field: String): Specification<T> = allOf(
    this?.equals?.let { value -> Specification { root, _, cb -> cb.equal(root.get<Int>(field), value) } },
    this?.greaterThan?.let { value -> Specification { root, _, cb -> cb.greaterThan(root.get(field), value) } },
    this?.lessThan?.let { value -> Specification { root, _, cb -> cb.lessThan(root.get(field), value) } },
)

fun <T : Any> DateTimeFilter?.toSpecification(field: String): Specification<T> = allOf(
    this?.after?.let { value -> Specification { root, _, cb -> cb.greaterThan(root.get<OffsetDateTime>(field), value) } },
    this?.before?.let { value -> Specification { root, _, cb -> cb.lessThan(root.get<OffsetDateTime>(field), value) } },
)
