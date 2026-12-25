package de.unistuttgart.iste.meitrex.reward

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.Course
import de.unistuttgart.iste.meitrex.generated.dto.RewardScores
import de.unistuttgart.iste.meitrex.generated.dto.ScoreboardItem
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.CURRENT_USER
import de.unistuttgart.iste.meitrex.platform.security.requireAccessToCourse
import graphql.GraphQLContext
import org.dataloader.DataLoader
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.stereotype.Controller
import reactor.core.publisher.Mono
import java.util.UUID
import java.util.concurrent.CompletableFuture

@Controller
class RewardController(private val service: RewardService, loaders: BatchLoaderRegistry) {
    init {
        loaders.forTypePair(UUID::class.java, RewardScores::class.java).registerMappedBatchLoader { courseIds, env ->
            val user = env.getContext<GraphQLContext>()!!.get<LoggedInUser>(CURRENT_USER)!!
            Mono.fromCallable { service.scoresOf(user.id, courseIds) }
        }
    }

    @QueryMapping
    fun userCourseRewardScores(@Argument courseId: UUID, @ContextValue currentUser: LoggedInUser): RewardScores {
        currentUser.requireAccessToCourse(courseId)
        service.requireEnabled(courseId)
        return service.scoresOf(currentUser.id, courseId)
    }

    @QueryMapping
    fun courseRewardScoresForUser(@Argument courseId: UUID, @Argument userId: UUID, @ContextValue currentUser: LoggedInUser): RewardScores {
        currentUser.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)
        service.requireEnabled(courseId)
        service.requireScoresOrMembership(userId, courseId)
        return service.scoresOf(userId, courseId)
    }

    @QueryMapping
    fun scoreboard(@Argument courseId: UUID, @ContextValue currentUser: LoggedInUser): List<ScoreboardItem> {
        currentUser.requireAccessToCourse(courseId)
        return service.scoreboard(courseId)
    }

    /** Not a `@BatchMapping`: one course without access in a list must not spoil the others. */
    @SchemaMapping
    fun rewardScores(
        course: Course,
        @ContextValue currentUser: LoggedInUser,
        loader: DataLoader<UUID, RewardScores>,
    ): CompletableFuture<RewardScores> {
        currentUser.requireAccessToCourse(course.id)
        service.requireEnabled(course.id)
        return loader.load(course.id)
    }

    @SchemaMapping(field = "scoreboard")
    fun scoreboardOfCourse(course: Course, @ContextValue currentUser: LoggedInUser): List<ScoreboardItem> = scoreboard(course.id, currentUser)
}
