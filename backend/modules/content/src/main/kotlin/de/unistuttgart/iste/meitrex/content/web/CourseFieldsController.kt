package de.unistuttgart.iste.meitrex.content.web

import de.unistuttgart.iste.meitrex.content.service.ContentService
import de.unistuttgart.iste.meitrex.content.service.CourseState
import de.unistuttgart.iste.meitrex.content.service.SectionService
import de.unistuttgart.iste.meitrex.content.service.SuggestionKey
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.CompositeProgressInformation
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.Skill
import de.unistuttgart.iste.meitrex.generated.dto.SkillType
import de.unistuttgart.iste.meitrex.generated.dto.Suggestion
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourses
import org.dataloader.DataLoader
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID
import java.util.concurrent.CompletableFuture

/** Fields this module adds to courses and chapters. Course members only: courses themselves are visible to everyone. */
@Controller
class CourseFieldsController(
    private val contents: ContentService,
    private val sections: SectionService,
) {
    @SchemaMapping
    fun suggestions(
        course: Course,
        @Argument amount: Int,
        @Argument skillTypes: List<SkillType>,
        @ContextValue currentUser: LoggedInUser,
        suggestionsOfCourses: DataLoader<SuggestionKey, List<Suggestion>>,
    ): CompletableFuture<List<Suggestion>> {
        currentUser.requireAccessToCourse(course.id)
        return suggestionsOfCourses.load(SuggestionKey(currentUser.id, course.id, amount, skillTypes.toSet()))
    }

    @SchemaMapping(field = "userProgress")
    fun courseProgress(
        course: Course,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<CourseKey, CourseState>,
    ): CompletableFuture<CompositeProgressInformation> {
        currentUser.requireAccessToCourse(course.id)
        return loader.load(CourseKey(currentUser.id, course.id)).thenApply { it.progress() }
    }

    @BatchMapping(field = "skills")
    fun skillsOfCourses(courses: List<Course>, @ContextValue currentUser: LoggedInUser): List<List<Skill>> {
        currentUser.requireAccessToCourses(courses.map { it.id })
        val byCourse = contents.skillsOfCourses(courses.map { it.id })
        return courses.map { byCourse[it.id].orEmpty() }
    }

    @SchemaMapping(field = "userProgress")
    fun chapterProgress(
        chapter: Chapter,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<CourseKey, CourseState>,
    ): CompletableFuture<CompositeProgressInformation> {
        currentUser.requireAccessToCourse(chapter.course.id)
        return loader.load(CourseKey(currentUser.id, chapter.course.id)).thenApply { it.progressOfChapter(chapter.id) }
    }

    @BatchMapping(field = "contents")
    fun contentsOfChapters(chapters: List<Chapter>, @ContextValue currentUser: LoggedInUser): List<List<Content>> =
        chapters.lookUp(currentUser) { contents.ofChapters(it) }

    @BatchMapping
    fun contentsWithNoSection(chapters: List<Chapter>, @ContextValue currentUser: LoggedInUser): List<List<Content>> =
        chapters.lookUp(currentUser) { contents.outsideOfSections(it) }

    @BatchMapping(field = "sections")
    fun sectionsOfChapters(chapters: List<Chapter>, @ContextValue currentUser: LoggedInUser): List<List<Section>> =
        chapters.lookUp(currentUser) { sections.ofChapters(it) }

    @BatchMapping(field = "skills")
    fun skillsOfChapters(chapters: List<Chapter>, @ContextValue currentUser: LoggedInUser): List<List<Skill>> =
        chapters.lookUp(currentUser) { contents.skillsOfChapters(it) }

    @BatchMapping
    fun achievableSkillTypes(chapters: List<Chapter>, @ContextValue currentUser: LoggedInUser): List<List<SkillType>> =
        chapters.lookUp(currentUser) { ids ->
            contents.ofChapters(ids).mapValues { (_, contents) ->
                contents.filterIsInstance<Assessment>().flatMap { it.assessmentMetadata.skillTypes }.distinct()
            }
        }

    private fun <T> List<Chapter>.lookUp(currentUser: LoggedInUser, load: (List<UUID>) -> Map<UUID, List<T>>): List<List<T>> {
        currentUser.requireAccessToCourses(map { it.course.id })
        val byChapter = load(map { it.id })
        return map { byChapter[it.id].orEmpty() }
    }
}
