package de.unistuttgart.iste.meitrex.content.web

import de.unistuttgart.iste.meitrex.content.service.ContentService
import de.unistuttgart.iste.meitrex.content.service.CourseState
import de.unistuttgart.iste.meitrex.content.service.ProgressService
import de.unistuttgart.iste.meitrex.content.service.SuggestionService
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.generated.dto.Assessment
import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.ProgressLogItem
import de.unistuttgart.iste.meitrex.generated.dto.SkillType
import de.unistuttgart.iste.meitrex.generated.dto.Suggestion
import de.unistuttgart.iste.meitrex.generated.dto.UpdateAssessmentInput
import de.unistuttgart.iste.meitrex.generated.dto.UpdateMediaContentInput
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.hasAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourses
import org.dataloader.DataLoader
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.BatchMapping
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID
import java.util.concurrent.CompletableFuture

@Controller
class ContentController(
    private val contents: ContentService,
    private val progress: ProgressService,
    private val suggestions: SuggestionService,
    private val courses: CourseApi,
) {
    @QueryMapping
    fun contentsByIds(@Argument ids: List<UUID>, @ContextValue currentUser: LoggedInUser): List<Content> =
        contents.get(ids).also { found -> currentUser.requireAccessToCourses(found.map { it.metadata.courseId }) }

    @QueryMapping
    fun findContentsByIds(@Argument ids: List<UUID>, @ContextValue currentUser: LoggedInUser): List<Content?> =
        contents.find(ids).map { content -> content?.takeIf { currentUser.hasAccessToCourse(it.metadata.courseId) } }

    @QueryMapping
    fun contentsByCourseIds(@Argument courseIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<List<Content>> {
        currentUser.requireAccessToCourses(courseIds)
        val byCourse = contents.ofCourses(courseIds)
        return courseIds.map { byCourse[it].orEmpty() }
    }

    @QueryMapping
    fun contentsByChapterIds(@Argument chapterIds: List<UUID>, @ContextValue currentUser: LoggedInUser): List<List<Content>> {
        currentUser.requireAccessToChapters(chapterIds)
        val byChapter = contents.ofChapters(chapterIds)
        return chapterIds.map { byChapter[it].orEmpty() }
    }

    @QueryMapping
    fun suggestionsByChapterIds(
        @Argument chapterIds: List<UUID>,
        @Argument amount: Int,
        @Argument skillTypes: List<SkillType>,
        @ContextValue currentUser: LoggedInUser,
    ): List<Suggestion> {
        currentUser.requireAccessToChapters(chapterIds)
        return suggestions.inChapters(currentUser.id, chapterIds, amount, skillTypes)
    }

    private fun LoggedInUser.requireAccessToChapters(chapterIds: List<UUID>) =
        requireAccessToCourses(courses.chaptersByIds(chapterIds.distinct()).map { it.course.id })

    // --- mutations ---

    /** Parent of the fields of the GraphQL type of the same name; whoever has one may change the content. */
    data class ContentMutation(val contentId: UUID)

    @MutationMapping
    fun mutateContent(@Argument contentId: UUID, @ContextValue currentUser: LoggedInUser): ContentMutation {
        currentUser.requireAccessToCourse(contents.courseIdOf(contentId), UserRoleInCourse.ADMINISTRATOR)
        return ContentMutation(contentId)
    }

    @SchemaMapping
    fun updateMediaContent(@Argument input: UpdateMediaContentInput, mutation: ContentMutation): MediaContent =
        contents.updateMediaContent(mutation.contentId, input)

    @SchemaMapping
    fun updateAssessment(@Argument input: UpdateAssessmentInput, mutation: ContentMutation): Assessment =
        contents.updateAssessment(mutation.contentId, input)

    @SchemaMapping
    fun deleteContent(mutation: ContentMutation): UUID = contents.delete(mutation.contentId)

    @SchemaMapping
    fun addTagToContent(@Argument tagName: String?, mutation: ContentMutation): Content = contents.addTag(mutation.contentId, tagName)

    @SchemaMapping
    fun removeTagFromContent(@Argument tagName: String?, mutation: ContentMutation): Content = contents.removeTag(mutation.contentId, tagName)

    // --- fields of every kind of content ---

    @BatchMapping(typeName = "Assessment")
    fun items(assessments: List<Assessment>): List<List<Item>> {
        val byContent = contents.itemsOf(assessments.map { it.id })
        return assessments.map { byContent[it.id].orEmpty() }
    }

    @SchemaMapping(typeName = "Content")
    fun userProgressData(
        content: Content,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<ContentKey, UserProgressData>,
    ): CompletableFuture<UserProgressData> = loader.load(ContentKey(currentUser.id, content.id))

    /** Students see their own progress only. */
    @SchemaMapping(typeName = "Content")
    fun progressDataForUser(
        content: Content,
        @Argument userId: UUID,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<ContentKey, UserProgressData>,
    ): CompletableFuture<UserProgressData> {
        if (userId != currentUser.id) currentUser.requireAccessToCourse(content.metadata.courseId, UserRoleInCourse.TUTOR)
        return loader.load(ContentKey(userId, content.id))
    }

    @SchemaMapping(typeName = "Content")
    fun isAvailableToBeWorkedOn(
        content: Content,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<CourseKey, CourseState>,
    ): CompletableFuture<Boolean> =
        loader.load(CourseKey(currentUser.id, content.metadata.courseId)).thenApply { it.isAvailable(content.id) }

    @BatchMapping(typeName = "UserProgressData")
    fun log(progressData: List<UserProgressData>): List<List<ProgressLogItem>> {
        val logs = progressData.groupBy({ it.userId }, { it.contentId }).mapValues { (userId, ids) -> progress.logs(userId, ids) }
        return progressData.map { logs.getValue(it.userId)[it.contentId].orEmpty() }
    }
}
