package de.unistuttgart.iste.meitrex.ai.web

import de.unistuttgart.iste.meitrex.ai.assist.Hints
import de.unistuttgart.iste.meitrex.ai.assist.ProactiveFeedbackStore
import de.unistuttgart.iste.meitrex.ai.tutor.TutorService
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.generated.dto.HintResponse
import de.unistuttgart.iste.meitrex.generated.dto.ProactiveFeedback
import de.unistuttgart.iste.meitrex.generated.dto.StartTutorTurnInput
import de.unistuttgart.iste.meitrex.platform.error.MissingGlobalPermissionsException
import graphql.schema.DataFetchingEnvironment
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.ContextValue
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.stereotype.Controller
import java.util.UUID

/** Everything here belongs to the user who asks; nobody can read the chats of others. */
@Controller
class TutorController(private val tutor: TutorService, private val hints: Hints, private val feedback: ProactiveFeedbackStore) {
    @QueryMapping
    fun tutorChats(@Argument courseId: UUID?, @Argument first: Int, @ContextValue currentUser: LoggedInUser, environment: DataFetchingEnvironment) =
        tutor.chats(currentUser, courseId, first, environment.selectionSet.contains("turns"))

    @QueryMapping
    fun tutorChat(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = tutor.chat(currentUser, id)

    @MutationMapping
    fun startTutorTurn(@Argument input: StartTutorTurnInput, @ContextValue currentUser: LoggedInUser) = tutor.start(currentUser, input)

    @MutationMapping
    fun stopTutorTurn(@Argument turnId: UUID, @ContextValue currentUser: LoggedInUser) = tutor.stop(currentUser, turnId)

    @MutationMapping
    fun renameTutorChat(@Argument id: UUID, @Argument title: String, @ContextValue currentUser: LoggedInUser) = tutor.rename(currentUser, id, title)

    @MutationMapping
    fun deleteTutorChat(@Argument id: UUID, @ContextValue currentUser: LoggedInUser) = tutor.delete(currentUser, id)

    @SubscriptionMapping
    fun tutorTurn(@Argument turnId: UUID, @ContextValue currentUser: LoggedInUser) = tutor.events(currentUser, turnId)

    @MutationMapping
    fun sendMessage(@Argument userInput: String, @Argument courseId: UUID?, @ContextValue currentUser: LoggedInUser) = tutor.sendMessage(currentUser, userInput, courseId)

    @MutationMapping
    fun generateHint(@Argument questionId: UUID, @ContextValue currentUser: LoggedInUser) = HintResponse(hints.generate(currentUser, questionId))

    @QueryMapping
    fun proactiveFeedback(@Argument assessmentId: UUID, @ContextValue currentUser: LoggedInUser): ProactiveFeedback? = feedback.latestFor(currentUser.id, assessmentId)

    @QueryMapping
    fun allProactiveFeedback(@ContextValue currentUser: LoggedInUser): List<ProactiveFeedback> = feedback.all(currentUser.id)

    @QueryMapping
    fun latestProactiveFeedback(@ContextValue currentUser: LoggedInUser): String? = feedback.takeLatest(currentUser.id)?.feedbackText

    @SubscriptionMapping
    fun proactiveFeedbackAdded(@Argument userId: UUID, @ContextValue currentUser: LoggedInUser) =
        if (userId == currentUser.id) feedback.subscribe(userId) else throw MissingGlobalPermissionsException()
}
