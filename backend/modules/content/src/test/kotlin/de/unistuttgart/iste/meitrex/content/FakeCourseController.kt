package de.unistuttgart.iste.meitrex.content

import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.Course
import org.springframework.boot.test.context.TestComponent
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID

/** Stands in for the course module, to whose types this module adds fields. */
@TestComponent
@Controller
class FakeCourseController {
    var courses: List<Course> = emptyList()
    var chapters: List<Chapter> = emptyList()

    @QueryMapping
    fun coursesByIds(@Argument ids: List<UUID>): List<Course> = ids.map { id -> courses.first { it.id == id } }

    @SchemaMapping(typeName = "Course", field = "chapters")
    fun chapters(@Suppress("unused") course: Course) = mapOf("elements" to chapters)
}
