package de.unistuttgart.iste.meitrex.platform.persistence

import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.repository.NoRepositoryBean

interface WithId<ID : Any> {
    val id: ID?
}

@NoRepositoryBean
interface MeitrexRepository<T : WithId<ID>, ID : Any> : JpaRepository<T, ID>

/** Throws [MeitrexNotFoundException] if there is no such entity. */
inline fun <reified T : WithId<ID>, ID : Any> MeitrexRepository<T, ID>.getOrThrow(id: ID): T =
    findById(id).orElseThrow { MeitrexNotFoundException(T::class.simpleName!!.removeSuffix("Entity"), id) }

/** Entities in the order of [ids], null where there is none. */
fun <T : WithId<ID>, ID : Any> MeitrexRepository<T, ID>.findAllInOrder(ids: List<ID>): List<T?> {
    val byId = findAllById(ids).associateBy { it.id }
    return ids.map { byId[it] }
}

/** Entities in the order of [ids]; throws [MeitrexNotFoundException] naming the missing ones. */
inline fun <reified T : WithId<ID>, ID : Any> MeitrexRepository<T, ID>.getAllInOrder(ids: List<ID>): List<T> {
    val found = findAllInOrder(ids)
    val missing = ids.filterIndexed { index, _ -> found[index] == null }
    if (missing.isNotEmpty()) {
        throw MeitrexNotFoundException("${T::class.simpleName!!.removeSuffix("Entity")}: no entities with ids ${missing.joinToString()}")
    }
    return found.filterNotNull()
}
