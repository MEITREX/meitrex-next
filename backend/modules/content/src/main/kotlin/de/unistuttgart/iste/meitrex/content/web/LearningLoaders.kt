package de.unistuttgart.iste.meitrex.content.web

import de.unistuttgart.iste.meitrex.content.service.CourseState
import de.unistuttgart.iste.meitrex.content.service.ProgressService
import de.unistuttgart.iste.meitrex.content.service.StageState
import de.unistuttgart.iste.meitrex.content.service.SuggestionKey
import de.unistuttgart.iste.meitrex.content.service.SuggestionService
import de.unistuttgart.iste.meitrex.generated.dto.Suggestion
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import java.util.UUID

data class CourseKey(val userId: UUID, val courseId: UUID)

data class StageKey(val userId: UUID, val stageId: UUID)

data class ContentKey(val userId: UUID, val contentId: UUID)

/** Found by the name of the controller's parameter, because the type of its values is just a list. */
private const val SUGGESTIONS = "suggestionsOfCourses"

/**
 * Loads once per request what many fields of a course page are worked out from. Controllers take, for example,
 * `loader: DataLoader<CourseKey, CourseState>`.
 */
@Component
class LearningLoaders(registry: BatchLoaderRegistry, progress: ProgressService, suggestions: SuggestionService) {
    init {
        registry.forName<SuggestionKey, List<Suggestion>>(SUGGESTIONS).registerMappedBatchLoader { keys, _ ->
            Mono.fromCallable { suggestions.inCourses(keys) }
        }
        registry.forTypePair(CourseKey::class.java, CourseState::class.java).registerMappedBatchLoader { keys, _ ->
            load(keys, { it.userId }, { it.courseId }, ::CourseKey, progress::courseStates)
        }
        registry.forTypePair(StageKey::class.java, StageState::class.java).registerMappedBatchLoader { keys, _ ->
            load(keys, { it.userId }, { it.stageId }, ::StageKey, progress::stageStates)
        }
        registry.forTypePair(ContentKey::class.java, UserProgressData::class.java).registerMappedBatchLoader { keys, _ ->
            load(keys, { it.userId }, { it.contentId }, ::ContentKey, progress::userProgress)
        }
    }

    private fun <K, V> load(
        keys: Set<K>,
        userId: (K) -> UUID,
        id: (K) -> UUID,
        key: (UUID, UUID) -> K,
        load: (UUID, Collection<UUID>) -> Map<UUID, V>,
    ): Mono<Map<K, V>> = Mono.fromCallable {
        keys.groupBy(userId, id).flatMap { (user, ids) -> load(user, ids).map { (id, value) -> key(user, id) to value } }.toMap()
    }
}
