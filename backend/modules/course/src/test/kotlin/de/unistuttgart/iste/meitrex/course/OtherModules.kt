package de.unistuttgart.iste.meitrex.course

import de.unistuttgart.iste.meitrex.generated.dto.Content
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import java.time.OffsetDateTime
import java.util.UUID

/** Stands in for the user and content modules, so that the fields added to their types can be read. */
@Controller
class OtherModules {
    var contents: List<Content> = emptyList()

    @QueryMapping
    fun findUserInfos(@Argument ids: List<UUID>) = ids.map { UserInfo(it, "u", "f", "l", "n", emptyList()) }

    @QueryMapping
    fun contentsByIds(@Argument ids: List<UUID>): List<Content> = ids.map { id -> contents.first { it.id == id } }
}

fun content(courseId: UUID, chapterId: UUID): Content {
    val id = UUID.randomUUID()
    val progress = UserProgressData(id, id, emptyList(), isLearned = false, isDueForReview = false)
    val metadata = ContentMetadata("Content", ContentType.MEDIA, OffsetDateTime.now(), 0, chapterId, courseId, emptyList())
    return MediaContent(id, metadata, progress, progress, isAvailableToBeWorkedOn = true, required = true)
}
