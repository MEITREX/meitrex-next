package de.unistuttgart.iste.meitrex.content.web

import de.unistuttgart.iste.meitrex.content.service.SectionService
import de.unistuttgart.iste.meitrex.content.service.StageState
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.generated.dto.Chapter
import de.unistuttgart.iste.meitrex.generated.dto.CreateSectionInput
import de.unistuttgart.iste.meitrex.generated.dto.CreateStageInput
import de.unistuttgart.iste.meitrex.generated.dto.Section
import de.unistuttgart.iste.meitrex.generated.dto.Stage
import de.unistuttgart.iste.meitrex.generated.dto.UpdateStageInput
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import org.dataloader.DataLoader
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.util.UUID
import java.util.concurrent.CompletableFuture

@Controller
class SectionController(private val sections: SectionService, private val courses: CourseApi) {
    @MutationMapping
    fun createSection(@Argument input: CreateSectionInput, @ContextValue currentUser: LoggedInUser): Section {
        val courseId = courses.courseIdOfChapter(input.chapterId)
        currentUser.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        return sections.create(courseId, input)
    }

    /** Returns the chapter, so that clients see its sections in the new order. */
    @MutationMapping
    fun updateSectionOrder(@Argument chapterId: UUID, @Argument sectionIds: List<UUID>, @ContextValue currentUser: LoggedInUser): Chapter {
        currentUser.requireAccessToCourse(courses.courseIdOfChapter(chapterId), UserRoleInCourse.ADMINISTRATOR)
        sections.reorder(chapterId, sectionIds)
        return courses.chaptersByIds(listOf(chapterId)).single()
    }

    /** Parent of the fields of the GraphQL type of the same name; whoever has one may change the section. */
    data class SectionMutation(val sectionId: UUID)

    @MutationMapping
    fun mutateSection(@Argument sectionId: UUID, @ContextValue currentUser: LoggedInUser): SectionMutation {
        currentUser.requireAccessToCourse(sections.courseIdOf(sectionId), UserRoleInCourse.ADMINISTRATOR)
        return SectionMutation(sectionId)
    }

    @SchemaMapping
    fun updateSectionName(@Argument name: String, mutation: SectionMutation): Section = sections.rename(mutation.sectionId, name)

    @SchemaMapping
    fun deleteSection(mutation: SectionMutation): UUID = sections.delete(mutation.sectionId)

    @SchemaMapping
    fun createStage(@Argument input: CreateStageInput, mutation: SectionMutation): Stage = sections.createStage(mutation.sectionId, input)

    @SchemaMapping
    fun updateStage(@Argument input: UpdateStageInput, mutation: SectionMutation): Stage = sections.updateStage(mutation.sectionId, input)

    @SchemaMapping
    fun deleteStage(@Argument id: UUID, mutation: SectionMutation): UUID = sections.deleteStage(mutation.sectionId, id)

    @SchemaMapping
    fun updateStageOrder(@Argument stages: List<UUID>, mutation: SectionMutation): Section = sections.reorderStages(mutation.sectionId, stages)

    // --- what depends on the user ---

    @SchemaMapping
    fun requiredContentsProgress(
        stage: Stage,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<StageKey, StageState>,
    ): CompletableFuture<Double> = loader.load(StageKey(currentUser.id, stage.id)).thenApply { it.requiredProgress }

    @SchemaMapping
    fun optionalContentsProgress(
        stage: Stage,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<StageKey, StageState>,
    ): CompletableFuture<Double> = loader.load(StageKey(currentUser.id, stage.id)).thenApply { it.optionalProgress }

    @SchemaMapping
    fun isAvailableToBeWorkedOn(
        stage: Stage,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<StageKey, StageState>,
    ): CompletableFuture<Boolean> = loader.load(StageKey(currentUser.id, stage.id)).thenApply { it.available }
}
