package de.unistuttgart.iste.meitrex.course.controller

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.course.persistence.CHAPTER_SORT_FIELDS
import de.unistuttgart.iste.meitrex.course.persistence.checkedSort
import de.unistuttgart.iste.meitrex.course.service.ChapterRequest
import de.unistuttgart.iste.meitrex.course.service.ChapterService
import de.unistuttgart.iste.meitrex.course.service.CourseQueries
import de.unistuttgart.iste.meitrex.course.service.MembershipService
import de.unistuttgart.iste.meitrex.course.service.deletedChapter
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.ChapterFilter
import de.unistuttgart.iste.meitrex.generated.dto.ChapterPayload
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.CreateChapterInput
import de.unistuttgart.iste.meitrex.generated.dto.Pagination
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.SortDirection
import de.unistuttgart.iste.meitrex.generated.dto.UpdateChapterInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.CURRENT_USER
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import graphql.GraphQLContext
import org.dataloader.DataLoader
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.stereotype.Controller
import reactor.core.publisher.Mono
import java.util.UUID
import java.util.concurrent.CompletableFuture

@Controller
class ChapterController(
    private val queries: CourseQueries,
    private val service: ChapterService,
    private val memberships: MembershipService,
    loaders: BatchLoaderRegistry,
) {
    init {
        loaders.forTypePair(ChapterRequest::class.java, ChapterPayload::class.java)
            .registerMappedBatchLoader { requests, environment ->
                val user = environment.getContext<GraphQLContext>()!!.get<LoggedInUser>(CURRENT_USER)!!
                Mono.fromCallable {
                    // the pages of a course ask for its chapters, lists of courses do not
                    memberships.noteOpened(user.id, requests.map { it.course.id }.toSet())
                    queries.findChapters(requests)
                }
            }
    }

    @SchemaMapping
    fun chapters(
        course: Course,
        @Argument filter: ChapterFilter?,
        @Argument sortBy: List<String>?,
        @Argument sortDirection: List<SortDirection>?,
        @Argument pagination: Pagination?,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<ChapterRequest, ChapterPayload>,
    ): CompletableFuture<ChapterPayload> {
        currentUser.requireAccessToCourse(course.id)
        val sort = checkedSort(CHAPTER_SORT_FIELDS, "number", sortBy, sortDirection)
        return loader.load(ChapterRequest(course, filter, sort, pagination))
    }

    @MutationMapping
    fun createChapter(@Argument input: CreateChapterInput, @ContextValue currentUser: LoggedInUser): Chapter {
        currentUser.requireAccessToCourse(input.courseId, UserRoleInCourse.ADMINISTRATOR)
        return service.create(input)
    }

    @MutationMapping
    fun updateChapter(@Argument input: UpdateChapterInput, @ContextValue currentUser: LoggedInUser): Chapter {
        currentUser.requireAccessToCourse(queries.courseIdOfChapter(input.id), UserRoleInCourse.ADMINISTRATOR)
        return service.update(input)
    }

    @MutationMapping
    fun deleteChapter(@Argument id: UUID, @ContextValue currentUser: LoggedInUser): UUID {
        currentUser.requireAccessToCourse(queries.courseIdOfChapter(id), UserRoleInCourse.ADMINISTRATOR)
        return service.delete(id)
    }

    @BatchMapping(typeName = "Section", field = "chapter")
    fun chapterOfSection(sections: List<Section>): Map<Section, Chapter> = chaptersOf(sections, { it.chapterId }, { it.courseId })

    @BatchMapping(typeName = "ContentMetadata", field = "chapter")
    fun chapterOfContent(metadata: List<ContentMetadata>): Map<ContentMetadata, Chapter> =
        chaptersOf(metadata, { it.chapterId }, { it.courseId })

    /** The field cannot be null, so a parent whose chapter is gone gets a stand-in; otherwise it would take the whole list with it. */
    private fun <T : Any> chaptersOf(parents: List<T>, chapterId: (T) -> UUID, courseId: (T) -> UUID): Map<T, Chapter> {
        val chapters = queries.existingChapters(parents.map(chapterId).distinct())
        val orphans = parents.filter { chapterId(it) !in chapters }
        val courses = if (orphans.isEmpty()) emptyMap() else queries.existingCourses(orphans.map(courseId).distinct())
        return parents.mapNotNull { parent ->
            val chapter = chapters[chapterId(parent)] ?: courses[courseId(parent)]?.let { deletedChapter(chapterId(parent), it) }
            chapter?.let { parent to it }
        }.toMap()
    }
}
