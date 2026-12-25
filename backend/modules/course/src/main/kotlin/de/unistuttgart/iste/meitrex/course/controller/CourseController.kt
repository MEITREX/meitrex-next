package de.unistuttgart.iste.meitrex.course.controller

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.course.service.CourseQueries
import de.unistuttgart.iste.meitrex.course.service.CourseService
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CourseFilter
import de.unistuttgart.iste.meitrex.generated.dto.CourseMembership
import de.unistuttgart.iste.meitrex.generated.dto.CoursePayload
import de.unistuttgart.iste.meitrex.generated.dto.CreateCourseInput
import de.unistuttgart.iste.meitrex.generated.dto.Pagination
import de.unistuttgart.iste.meitrex.generated.dto.SortDirection
import de.unistuttgart.iste.meitrex.generated.dto.UpdateCourseInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireGlobalPermission
import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.stereotype.Controller
import reactor.core.publisher.Mono
import java.util.UUID
import java.util.concurrent.CompletableFuture

@Controller
class CourseController(private val queries: CourseQueries, private val service: CourseService, loaders: BatchLoaderRegistry) {
    init {
        loaders.forName<Course, List<CourseMembership>>(MEMBERSHIPS).registerMappedBatchLoader { courses, _ ->
            Mono.fromCallable { courses.associateWith { queries.membershipsInCourse(it.id) } }
        }
    }

    @QueryMapping
    fun courses(
        @Argument filter: CourseFilter?,
        @Argument sortBy: List<String>?,
        @Argument sortDirection: List<SortDirection>?,
        @Argument pagination: Pagination?,
        @ContextValue currentUser: LoggedInUser,
    ): CoursePayload = queries.findCourses(filter, sortBy, sortDirection, pagination, currentUser)

    @QueryMapping
    fun coursesByIds(@Argument ids: List<UUID>, @ContextValue currentUser: LoggedInUser): List<Course> {
        val courses = queries.coursesByIds(ids)
        val hidden = courses.filterNot { it.published || currentUser.isSuperUser || currentUser.isMemberOf(it.id) }
        if (hidden.isNotEmpty()) throw MeitrexNotFoundException("Course", hidden.joinToString { it.id.toString() })
        return courses
    }

    @MutationMapping
    fun createCourse(
        @Argument input: CreateCourseInput,
        @ContextValue currentUser: LoggedInUser,
        context: GraphQLContext,
    ): Course {
        currentUser.requireGlobalPermission(LoggedInUser.RealmRole.COURSE_CREATOR)
        return service.create(input, currentUser.id).also { context.addMembership(currentUser, it, UserRoleInCourse.ADMINISTRATOR) }
    }

    @MutationMapping
    fun updateCourse(@Argument input: UpdateCourseInput, @ContextValue currentUser: LoggedInUser): Course {
        currentUser.requireAccessToCourse(input.id, UserRoleInCourse.ADMINISTRATOR)
        return service.update(input)
    }

    @MutationMapping
    fun deleteCourse(@Argument id: UUID, @ContextValue currentUser: LoggedInUser): UUID {
        currentUser.requireAccessToCourse(id, UserRoleInCourse.ADMINISTRATOR)
        return service.delete(id)
    }

    /** Missing for those who may not open the course. */
    @BatchMapping
    fun numberOfCourseMemberships(courses: List<Course>, @ContextValue currentUser: LoggedInUser): Map<Course, Int> {
        val open = courses.filter { currentUser.hasAccessToCourse(it.id) }
        val counts = queries.memberCounts(open.map { it.id })
        return open.associateWith { counts[it.id] ?: 0 }
    }

    @SchemaMapping
    fun memberships(
        course: Course,
        @ContextValue currentUser: LoggedInUser,
        environment: DataFetchingEnvironment,
    ): CompletableFuture<List<CourseMembership>> {
        currentUser.requireAccessToCourse(course.id, UserRoleInCourse.TUTOR)
        return environment.getDataLoader<Course, List<CourseMembership>>(MEMBERSHIPS)!!.load(course)
    }

    @BatchMapping(typeName = "ContentMetadata", field = "course")
    fun courseOfContent(metadata: List<ContentMetadata>): Map<ContentMetadata, Course> {
        val courses = queries.existingCourses(metadata.map { it.courseId }.distinct())
        return metadata.mapNotNull { content -> courses[content.courseId]?.let { content to it } }.toMap()
    }

    private companion object {
        const val MEMBERSHIPS = "courseMemberships"
    }
}
