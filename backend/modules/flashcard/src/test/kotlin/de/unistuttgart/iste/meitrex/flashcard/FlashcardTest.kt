package de.unistuttgart.iste.meitrex.flashcard

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.content.ContentApi
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.ItemChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.AssessmentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.BloomLevel
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.FlashcardSetAssessment
import de.unistuttgart.iste.meitrex.generated.dto.Item
import de.unistuttgart.iste.meitrex.generated.dto.ItemInput
import de.unistuttgart.iste.meitrex.generated.dto.UserProgressData
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.test.tester.GraphQlTester
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

private const val ITEM = "{associatedSkills: [], associatedBloomLevels: [APPLY]}"

@ModuleTest
class FlashcardTest(
    @Autowired val api: GraphQlApi,
    @Autowired val published: PublishedEvents,
    @Autowired val events: DomainEvents,
    @Autowired val settings: SettingsService,
    @Autowired val jdbc: JdbcTemplate,
) {
    @MockkBean
    lateinit var content: ContentApi

    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    private val course = UUID.randomUUID()
    private val chapter = UUID.randomUUID()
    private val admin = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
    private val student = userInCourse(course)
    private val created = mutableListOf<UUID>()
    private val locked = mutableSetOf<UUID>()

    @BeforeEach
    fun setUp() {
        every { courses.courseIdOfChapter(chapter) } returns course
        every { content.createAssessment(course, any()) } answers { assessment() }
        every { content.addItem(any(), any()) } answers {
            Item(UUID.randomUUID(), emptyList(), secondArg<de.unistuttgart.iste.meitrex.generated.dto.CreateItemInput>().associatedBloomLevels)
        }
        every { content.deleteContent(any()) } just Runs
        every { content.isAvailableToBeWorkedOn(any(), any()) } answers { firstArg() !in locked }
        every { content.contentIdsAvailableTo(any(), listOf(course)) } answers { created - locked }
        every { content.updateItem(any(), any()) } answers { Item(secondArg<ItemInput>().id!!, emptyList(), emptyList()) }
    }

    private fun assessment(): FlashcardSetAssessment {
        val id = UUID.randomUUID()
        created += id
        val progress = UserProgressData(userId = admin.id, contentId = id, log = emptyList(), isLearned = false, isDueForReview = false)
        return FlashcardSetAssessment(
            assessmentMetadata = AssessmentMetadata(1, emptyList(), null, false),
            id = id,
            metadata = ContentMetadata("Cards", ContentType.FLASHCARDS, OffsetDateTime.now(), 1, chapter, course, emptyList()),
            userProgressData = progress,
            progressDataForUser = progress,
            items = emptyList(),
            isAvailableToBeWorkedOn = true,
            required = false,
        )
    }

    private fun run(user: LoggedInUser, document: String): GraphQlTester.Response = api.asUser(user).document(document).execute()

    private fun GraphQlTester.Response.failsWith(message: String) {
        errors().satisfy { errors -> assertThat(errors.map { it.message }).anyMatch { message in it.orEmpty() } }
    }

    private fun card(name: String) = """[{label: "Front", text: "$name?", isQuestion: true, isAnswer: false},
        {label: "Back", text: "$name!", isQuestion: false, isAnswer: true}]"""

    private fun create(cards: String = "", items: String = "", user: LoggedInUser = admin, type: String = "FLASHCARDS") = run(
        user,
        """mutation { createFlashcardSetAssessment(
            assessmentInput: {
                metadata: {name: "Cards", type: $type, suggestedDate: "2026-01-01T00:00:00Z", rewardPoints: 1, chapterId: "$chapter"}
                assessmentMetadata: {skillPoints: 1, skillTypes: [REMEMBER]}
                items: [$items]
            }
            flashcardSetInput: {flashcards: [$cards]}
        ) { id items { id associatedBloomLevels }
            flashcardSet { assessmentId courseId flashcards { itemId sides { label text isQuestion isAnswer } userProgressData { learningInterval nextLearn } } } } }""",
    )

    private class Cards(val set: UUID, val ids: List<UUID>)

    private fun createCards(vararg names: String): Cards {
        val response = create(names.joinToString { "{sides: ${card(it)}}" })
        return Cards(
            response.path("createFlashcardSetAssessment.id").entity(UUID::class.java).get(),
            response.path("createFlashcardSetAssessment.flashcardSet.flashcards[*].itemId").entityList(UUID::class.java).get(),
        )
    }

    private fun mutate(set: UUID, fields: String, user: LoggedInUser = admin) =
        run(user, """mutation { mutateFlashcardSet(assessmentId: "$set") { $fields } }""")

    private fun learn(card: UUID, successful: Boolean, user: LoggedInUser = student) = run(
        user,
        """mutation { logFlashcardLearned(input: {flashcardId: "$card", successful: $successful}) {
            success nextLearnDate flashcardSetProgress { percentageLearned correctness } } }""",
    )

    private fun GraphQlTester.Response.reports(percentage: Double, correctness: Double) {
        path("logFlashcardLearned.flashcardSetProgress.percentageLearned").entity(Double::class.java).isEqualTo(percentage)
        path("logFlashcardLearned.flashcardSetProgress.correctness").entity(Double::class.java).isEqualTo(correctness)
    }

    private fun GraphQlTester.Response.daysUntilNext(): Long {
        val next = path("logFlashcardLearned.nextLearnDate").entity(OffsetDateTime::class.java).get()
        return ChronoUnit.DAYS.between(OffsetDateTime.now(), next.plusMinutes(5))
    }

    private fun due(user: LoggedInUser = student) =
        run(user, """{ dueFlashcardsByCourseId(courseId: "$course") { itemId } }""")
            .path("dueFlashcardsByCourseId[*].itemId").entityList(UUID::class.java).get()

    @Test
    fun `creating a set links every card to its own item`() {
        val response = create("{sides: ${card("a")}}, {sides: ${card("b")}}", items = ITEM)
        val items = response.path("createFlashcardSetAssessment.items[*].id").entityList(UUID::class.java).get()
        response.path("createFlashcardSetAssessment.items[0].associatedBloomLevels[0]").entity(BloomLevel::class.java).isEqualTo(BloomLevel.APPLY)
            .path("createFlashcardSetAssessment.flashcardSet.flashcards[*].itemId").entityList(UUID::class.java).containsExactly(*items.toTypedArray())
            .path("createFlashcardSetAssessment.flashcardSet.flashcards[1].sides[0].text").entity(String::class.java).isEqualTo("b?")
            .path("createFlashcardSetAssessment.flashcardSet.flashcards[1].sides[0].isQuestion").entity(Boolean::class.java).isEqualTo(true)
            .path("createFlashcardSetAssessment.flashcardSet.flashcards[1].sides[0].isAnswer").entity(Boolean::class.java).isEqualTo(false)
            .path("createFlashcardSetAssessment.flashcardSet.flashcards[1].userProgressData.learningInterval").entity(Int::class.java).isEqualTo(1)
            .path("createFlashcardSetAssessment.flashcardSet.flashcards[1].userProgressData.nextLearn").valueIsNull()
        assertThat(published.of<NotificationEvent>().single().link).startsWith("/courses/$course/flashcards/")
        assertThat(published.of<NotificationEvent>().single().title).isEqualTo("New flashcards: Cards")
        create(items = ITEM).failsWith("more items than flashcards")
        create(type = "QUIZ").failsWith("must be FLASHCARDS")
    }

    @Test
    fun `only administrators create, change and delete sets`() {
        val cards = createCards("a")
        val stranger = userInCourse(UUID.randomUUID(), UserRoleInCourse.ADMINISTRATOR)
        listOf(student, userInCourse(course, UserRoleInCourse.TUTOR), stranger).forEach { user ->
            create(user = user).failsWith("no access to course")
            mutate(cards.set, """deleteFlashcard(id: "${cards.ids[0]}")""", user).failsWith("no access to course")
            run(user, """mutation { deleteFlashcardSet(assessmentId: "${cards.set}") }""").failsWith("no access to course")
        }
        val other = createCards("b")
        mutate(cards.set, """createFlashcard(assessmentId: "${other.set}", item: $ITEM, flashcardInput: {sides: ${card("c")}}) { flashcard { itemId } }""")
            .failsWith("must be the one given")
        mutate(cards.set, """deleteFlashcard(id: "${other.ids[0]}")""").failsWith("not found")
    }

    @Test
    fun `cards are added, changed and deleted together with their items`() {
        val cards = createCards("a", "b")
        val added = mutate(cards.set, """createFlashcard(assessmentId: "${cards.set}", item: $ITEM, flashcardInput: {sides: ${card("c")}}) { flashcard { itemId } }""")
            .path("mutateFlashcardSet.createFlashcard.flashcard.itemId").entity(UUID::class.java).get()
        fun update(id: UUID, sides: String) = mutate(
            cards.set,
            """updateFlashcard(assessmentId: "${cards.set}", item: {associatedSkills: [], associatedBloomLevels: []},
                flashcardInput: {itemId: "$id", sides: $sides}) { flashcard { sides { text } } }""",
        )
        update(cards.ids[0], card("new")).path("mutateFlashcardSet.updateFlashcard.flashcard.sides[*].text").entityList(String::class.java).containsExactly("new?", "new!")
        verify { content.updateItem(cards.set, match { it.id == cards.ids[0] }) }
        update(UUID.randomUUID(), card("x")).failsWith("not found")
        update(cards.ids[0], """[{label: "l", text: "a", isQuestion: true, isAnswer: false}, {label: "l", text: "a", isQuestion: false, isAnswer: false}]""")
            .failsWith("at least a question or an answer")
        update(cards.ids[0], """[{label: "l", text: "a", isQuestion: true, isAnswer: false}, {label: "l", text: "a", isQuestion: true, isAnswer: false}]""")
            .failsWith("one Question Side and one Answer Side")

        mutate(cards.set, """deleteFlashcard(id: "${cards.ids[1]}")""")
            .path("mutateFlashcardSet.deleteFlashcard").entity(UUID::class.java).isEqualTo(cards.ids[1])
        assertThat(published.of<ItemChangeEvent>()).containsExactly(ItemChangeEvent(cards.ids[1], CrudOperation.DELETE))
        run(student, """{ findFlashcardSetsByAssessmentIds(assessmentIds: ["${cards.set}"]) { flashcards { itemId } } }""")
            .path("findFlashcardSetsByAssessmentIds[0].flashcards[*].itemId").entityList(UUID::class.java).containsExactly(cards.ids[0], added)
    }

    @Test
    fun `names the pictures on both sides of its cards`() {
        createCards("a")
        val picture = UUID.randomUUID()
        val back = """[{\"type\":\"mediaRecord\",\"id\":\"$picture\",\"children\":[{\"text\":\"\"}]}]"""
        create("""{sides: [{label: "Front", text: "x", isQuestion: true, isAnswer: false}, {label: "Back", text: "$back", isQuestion: false, isAnswer: true}]}""")
        assertThat(published.of<AssessmentContentMutatedEvent>().last().embeddedMediaRecordIds).containsExactly(picture)
    }

    @Test
    fun `the published text contains no card backs`() {
        createCards("a", "b")
        assertThat(published.of<AssessmentContentMutatedEvent>().last().taskInformationList.map { it.publicText })
            .containsExactly("Flashcard\n\nFront: a?", "Flashcard\n\nFront: b?")
        create("""{sides: [{label: "German", text: "Haus", isQuestion: true, isAnswer: true}, {label: "English", text: "house", isQuestion: true, isAnswer: true}]}""")
        assertThat(published.of<AssessmentContentMutatedEvent>().last().taskInformationList.single().publicText).isEqualTo("Flashcard\n\nGerman: Haus")
    }

    @Test
    fun `cards and sets are visible to members of the course`() {
        val cards = createCards("a", "b")
        val byIds = """{ flashcardsByIds(itemIds: ["${cards.ids[1]}", "${cards.ids[0]}"]) { itemId } }"""
        run(student, byIds).path("flashcardsByIds[*].itemId").entityList(UUID::class.java).containsExactly(cards.ids[1], cards.ids[0])
        run(userInCourse(UUID.randomUUID()), byIds).failsWith("no access to course")
        run(student, """{ flashcardsByIds(itemIds: ["${UUID.randomUUID()}"]) { itemId } }""").failsWith("no entities with ids")
        val sets = """{ findFlashcardSetsByAssessmentIds(assessmentIds: ["${UUID.randomUUID()}", "${cards.set}"]) { assessmentId } }"""
        run(student, sets).path("findFlashcardSetsByAssessmentIds[0]").valueIsNull()
            .path("findFlashcardSetsByAssessmentIds[1].assessmentId").entity(UUID::class.java).isEqualTo(cards.set)
        run(userInCourse(UUID.randomUUID()), sets).path("findFlashcardSetsByAssessmentIds[1]").valueIsNull()
    }

    @Test
    fun `the interval doubles with success, halves with failure and is at least a day`() {
        assertThat(nextInterval(5, successful = false, maximum = 100)).isEqualTo(2)
        assertThat(nextInterval(Int.MAX_VALUE, successful = true, maximum = 36_500)).isEqualTo(36_500)
        val card = createCards("a").ids.single()
        assertThat(learn(card, true).daysUntilNext()).isEqualTo(2)
        assertThat(learn(card, true).daysUntilNext()).isEqualTo(4)
        assertThat(learn(card, false).daysUntilNext()).isEqualTo(2)
        assertThat(learn(card, false).daysUntilNext()).isEqualTo(1)
        assertThat(learn(card, false).daysUntilNext()).isEqualTo(1)
        settings.set(MAXIMUM_INTERVAL.key, 3, course)
        learn(card, true)
        assertThat(learn(card, true).daysUntilNext()).isEqualTo(3)
        settings.reset(MAXIMUM_INTERVAL.key, course)
        run(student, """{ flashcardsByIds(itemIds: ["$card"]) { userProgressData { learningInterval lastLearned } } }""")
            .path("flashcardsByIds[0].userProgressData.learningInterval").entity(Int::class.java).isEqualTo(3)
            .path("flashcardsByIds[0].userProgressData.lastLearned").entity(OffsetDateTime::class.java)
            .satisfies { assertThat(it).isCloseTo(OffsetDateTime.now(), within(1, ChronoUnit.MINUTES)) }
    }

    @Test
    fun `learned cards are due once their date has passed, new ones are not`() {
        val (a, b, c) = createCards("a", "b", "c").ids
        learn(a, true)
        learn(b, true)
        learn(c, true, userInCourse(course))
        assertThat(due()).isEmpty()
        jdbc.update("update flashcard.flashcard_progress set next_learn = now() - interval '1 minute' where flashcard_id in (?, ?)", a, c)
        assertThat(due()).containsExactly(a)
        learn(a, false)
        assertThat(due()).isEmpty()
        run(userInCourse(UUID.randomUUID()), """{ dueFlashcardsByCourseId(courseId: "$course") { itemId } }""").failsWith("no access to course")
    }

    @Test
    fun `a set is finished when every card was learned, then a new round begins`() {
        val cards = createCards("a", "b")
        val (a, b) = cards.ids
        learn(a, false).reports(0.5, 0.0)
        learn(a, true).reports(0.5, 1.0)
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        learn(b, false).reports(1.0, 0.5)
        assertThat(published.of<ContentProgressedEvent>()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("eventId").containsExactly(
            ContentProgressedEvent(
                student.id, cards.set, success = true, correctness = 0.5,
                responses = listOf(ContentProgressedEvent.Response(a, 1f), ContentProgressedEvent.Response(b, 0f)),
                contentType = ContentProgressedEvent.ContentType.FLASHCARDS,
            ),
        )
        learn(b, true).reports(0.5, 1.0)
        assertThat(published.of<ContentProgressedEvent>()).hasSize(1)
        learn(a, true).reports(1.0, 1.0)
        assertThat(published.of<ContentProgressedEvent>().last().correctness).isEqualTo(1.0)
    }

    @Test
    fun `other sets and other users do not count towards a round`() {
        val cards = createCards("a", "b")
        val other = createCards("c", "d")
        val classmate = userInCourse(course)
        learn(other.ids[0], true)
        learn(cards.ids[0], true)
        assertThat(published.of<ContentProgressedEvent>()).isEmpty()
        cards.ids.forEach { learn(it, true, classmate) }
        assertThat(published.of<ContentProgressedEvent>().map { it.userId }).containsExactly(classmate.id)
        learn(cards.ids[1], false).reports(1.0, 0.5)
        assertThat(published.of<ContentProgressedEvent>().last().userId).isEqualTo(student.id)
    }

    @Test
    fun `learning needs access and an existing card`() {
        val card = createCards("a").ids.single()
        learn(card, true, userInCourse(UUID.randomUUID())).failsWith("no access to course")
        learn(UUID.randomUUID(), true).failsWith("not found")
    }

    @Test
    fun `students neither see nor learn the cards of a locked set`() {
        val open = createCards("a")
        val cards = createCards("b", "c")
        cards.ids.forEach { learn(it, true) }
        val progressed = published.of<ContentProgressedEvent>().size
        jdbc.update("update flashcard.flashcard_progress set next_learn = now() - interval '1 minute'")
        assertThat(due()).containsExactlyElementsOf(cards.ids)
        locked += cards.set

        val tutor = userInCourse(course, UserRoleInCourse.TUTOR)
        fun visible(user: LoggedInUser) = run(
            user,
            """{ findFlashcardSetsByAssessmentIds(assessmentIds: ["${cards.set}", "${open.set}"]) { assessmentId flashcards { itemId } }
                 flashcardsByIds(itemIds: ["${cards.ids[0]}", "${open.ids[0]}"]) { itemId } }""",
        )
        visible(student).path("findFlashcardSetsByAssessmentIds[0].assessmentId").entity(UUID::class.java).isEqualTo(cards.set)
            .path("findFlashcardSetsByAssessmentIds[0].flashcards").entityList(Any::class.java).hasSize(0)
            .path("findFlashcardSetsByAssessmentIds[1].flashcards").entityList(Any::class.java).hasSize(1)
            .path("flashcardsByIds[*].itemId").entityList(UUID::class.java).containsExactly(open.ids[0])
        visible(tutor).path("findFlashcardSetsByAssessmentIds[0].flashcards").entityList(Any::class.java).hasSize(2)
            .path("flashcardsByIds").entityList(Any::class.java).hasSize(2)
        assertThat(due()).isEmpty()
        cards.ids.forEach { learn(it, true).failsWith("This content is not open yet") }
        assertThat(published.of<ContentProgressedEvent>()).hasSize(progressed)
        learn(cards.ids[0], true, tutor).path("logFlashcardLearned.success").entity(Boolean::class.java).isEqualTo(true)
    }

    @Test
    fun `a set stays if its content cannot be deleted`() {
        val cards = createCards("a")
        every { content.deleteContent(cards.set) } throws IllegalStateException("no")
        run(admin, """mutation { deleteFlashcardSet(assessmentId: "${cards.set}") }""").failsWith("Something went wrong")
        assertThat(jdbc.queryForObject("select count(*) from flashcard.flashcard", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `deleting a set deletes its items, its content and all progress`() {
        val cards = createCards("a", "b")
        learn(cards.ids[0], true)
        run(admin, """mutation { deleteFlashcardSet(assessmentId: "${cards.set}") }""").path("deleteFlashcardSet").hasValue()
        assertThat(published.of<ItemChangeEvent>().map { it.itemId }).containsExactlyElementsOf(cards.ids)
        assertThat(jdbc.queryForObject("select count(*) from flashcard.flashcard_progress", Int::class.java)).isZero()
        verify(exactly = 1) { content.deleteContent(cards.set) }
        events.publish(ContentChangeEvent(listOf(cards.set), CrudOperation.DELETE))
        await().atMost(Duration.ofSeconds(10)).untilAsserted {
            assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
        }
    }

    @Test
    fun `a set disappears with its content, however often the event arrives`() {
        val cards = createCards("a")
        events.publish(ContentChangeEvent(listOf(cards.set), CrudOperation.UPDATE))
        repeat(2) { events.publish(ContentChangeEvent(listOf(UUID.randomUUID(), cards.set), CrudOperation.DELETE)) }
        await().atMost(Duration.ofSeconds(10)).untilAsserted {
            assertThat(jdbc.queryForObject("select count(*) from flashcard.flashcard_set", Int::class.java)).isZero()
            assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
        }
    }

    @Test
    fun `the data of a user is deleted, in one course or everywhere`() {
        val other = userInCourse(course)
        val elsewhere = UUID.randomUUID()
        val sets = listOf(createCards("a", "b"), createCards("c", "d"))
        for (user in listOf(student, other)) sets.forEach { learn(it.ids[0], true, user) }
        jdbc.update("update flashcard.flashcard_set set course_id = ? where assessment_id = ?", elsewhere, sets[1].set)
        fun rows(user: LoggedInUser) = listOf("flashcard_progress", "flashcard_set_progress")
            .map { jdbc.queryForObject("select count(*) from flashcard.$it where user_id = ?", Int::class.java, user.id) }
        fun delete(courseId: UUID?) {
            events.publish(UserDataDeletionEvent(student.id, courseId))
            await().atMost(Duration.ofSeconds(10)).untilAsserted {
                assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
            }
        }

        every { courses.membershipsOfUser(student.id) } returns listOf(mockk { every { courseId } returns this@FlashcardTest.course })
        delete(course) // is a member again
        assertThat(rows(student)).containsExactly(2, 2)
        delete(elsewhere)
        assertThat(rows(student)).containsExactly(1, 1)
        repeat(2) { delete(null) }
        assertThat(rows(student)).containsExactly(0, 0)
        assertThat(rows(other)).containsExactly(2, 2)
    }

    @Test
    fun `cards learned again before their time are marked as not due`() {
        val card = createCards("a").ids.single()
        fun reported() = published.of<ContentProgressedEvent>().last().responses.single().wasDue
        learn(card, true)
        assertThat(reported()).describedAs("new").isTrue()
        learn(card, true)
        assertThat(reported()).describedAs("again on the same day").isFalse()
        jdbc.update("update flashcard.flashcard_progress set next_learn = now() - interval '1 minute'")
        learn(card, true)
        assertThat(reported()).describedAs("due").isTrue()
    }

    @Test
    fun `a card practised early counts if it is due later in the same round`() {
        val (first, second) = createCards("a", "b").ids
        fun reported() = published.of<ContentProgressedEvent>().last().responses.associate { it.itemId to it.wasDue }
        listOf(first, second).forEach { learn(it, true) }
        learn(first, true)
        jdbc.update("update flashcard.flashcard_progress set next_learn = now() - interval '1 minute'")
        repeat(2) { learn(first, true) }
        learn(second, true)
        assertThat(published.of<ContentProgressedEvent>()).hasSize(2)
        assertThat(reported()).isEqualTo(mapOf(first to true, second to true))
    }

    @Test
    fun `a script cannot report rounds without end`() {
        val card = createCards("a").ids.single()
        learn(card, true)
        jdbc.update("update flashcard.flashcard_set_progress set rounds_of_day = ?", ROUNDS_PER_DAY.default - 1)
        repeat(3) { learn(card, true).reports(1.0, 1.0) }
        assertThat(published.of<ContentProgressedEvent>()).hasSize(2)
        jdbc.update("update flashcard.flashcard_set_progress set day = day - 1")
        learn(card, true)
        assertThat(published.of<ContentProgressedEvent>()).hasSize(3)
        jdbc.update("update flashcard.flashcard_set_progress set rounds_of_day = 5")
        settings.set(ROUNDS_PER_DAY.key, 5, null)
        learn(card, true)
        assertThat(published.of<ContentProgressedEvent>()).hasSize(3)
    }
}
