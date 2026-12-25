package de.unistuttgart.iste.meitrex.ai.search

import de.unistuttgart.iste.meitrex.ai.AiFeatures
import de.unistuttgart.iste.meitrex.ai.toSqlArray
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.UUID

/** Which documents may be given to a model: those with at least one course that has AI switched on. */
@Component
class ModelConsent(private val jdbc: JdbcClient, private val features: AiFeatures) {
    /** The courses with AI among those that have documents, for conditions such as `course_ids && :courses::uuid[]`. */
    fun courses(): List<UUID> = jdbc.sql("select distinct unnest(course_ids) from ai.source").query(UUID::class.java).list().filterNotNull().filter { features.anyModel(listOf(it)) }

    fun filter(sourceIds: Collection<UUID>): Set<UUID> {
        val courses = jdbc.sql("select id, unnest(course_ids) as course from ai.source where id = any(:ids::uuid[])").param("ids", sourceIds.toSqlArray())
            .query { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getObject("course", UUID::class.java) }.list()
        val allowed = courses.map { it.second }.distinct().filter { features.anyModel(listOf(it)) }.toSet()
        return courses.filter { it.second in allowed }.map { it.first }.toSet()
    }
}
