# Add a feature

This page follows a small feature through all layers: students mark flashcards for later. It is an example, not a part of the
platform. The code compiles and its tests pass if you add it to the module `flashcard`.

## 1. The schema

Decide first what the web application needs. Create `marks.graphqls` in `backend/schema/src/main/resources/graphql/flashcard/`:

```graphql
extend type Flashcard {
  """Whether the current user has marked the card for later."""
  isMarked: Boolean! @skipcodegen
}

extend type Mutation {
  """Marks a card for later, or removes the mark."""
  markFlashcard(itemId: UUID!, marked: Boolean!): Flashcard!
}
```

`@skipcodegen` says that the field is resolved on request and isn't part of the DTO. More in [GraphQL](graphql.md).

## 2. The table

Create `V06_002__flashcard_marks.sql` in `src/main/resources/db/migration/` of the module. 06 is the number of the module, 002
the next free one. Never change a migration that has been released.

```sql
create table flashcard.mark (
    flashcard_id uuid not null references flashcard.flashcard on delete cascade,
    user_id      uuid not null,
    primary key (flashcard_id, user_id)
);
```

The foreign key removes the marks together with the card. For ids of other modules see [Deletion](deletion.md).

## 3. The code

`FlashcardMarks.kt` in the module, without its imports:

```kotlin
/** Exists while a user has marked a card for later. */
@Entity
@Table(schema = "flashcard", name = "mark")
class MarkEntity(@EmbeddedId override val id: CardAndUser) : WithId<CardAndUser>

interface MarkRepository : MeitrexRepository<MarkEntity, CardAndUser> {
    @Query("select m.id.flashcardId from MarkEntity m where m.id.userId = :userId and m.id.flashcardId in :cards")
    fun markedOf(userId: UUID, cards: Collection<UUID>): Set<UUID>
}

@Service
@Transactional
class MarkService(
    private val marks: MarkRepository,
    private val flashcards: FlashcardRepository,
    private val availability: SetAvailability,
) {
    @Transactional(readOnly = true)
    fun markedOf(userId: UUID, cards: List<UUID>): Set<UUID> = marks.markedOf(userId, cards)

    fun mark(cardId: UUID, marked: Boolean, user: LoggedInUser): Flashcard {
        val card = flashcards.getOrThrow(cardId)
        user.requireAccessToCourse(card.set.courseId)
        availability.requireAvailable(card.set, user)
        val id = CardAndUser(cardId, user.id)
        if (marked) marks.save(MarkEntity(id)) else marks.deleteById(id)
        return card.toDto()
    }
}

@Controller
class MarkController(private val service: MarkService) {
    @MutationMapping
    fun markFlashcard(@Argument itemId: UUID, @Argument marked: Boolean, @ContextValue currentUser: LoggedInUser): Flashcard =
        service.mark(itemId, marked, currentUser)

    @BatchMapping(typeName = "Flashcard")
    fun isMarked(flashcards: List<Flashcard>, @ContextValue currentUser: LoggedInUser): Map<Flashcard, Boolean> {
        val marked = service.markedOf(currentUser.id, flashcards.map { it.itemId })
        return flashcards.associateWith { it.itemId in marked }
    }
}
```

Three things are typical:

- The course comes from the card in the database, not from the client. See [Permissions](permissions.md).
- The set may still be locked for the student, so access to the course isn't enough.
- `isMarked` gets all cards of an answer at once and sends one statement.

## 4. The tests

Add to `FlashcardTest`:

```kotlin
@Test
fun `a mark belongs to one user and needs access to the course`() {
    val card = createCards("a").ids.single()
    fun mark(user: LoggedInUser) = run(user, """mutation { markFlashcard(itemId: "$card", marked: true) { isMarked } }""")
    fun isMarked(user: LoggedInUser) = run(user, """{ flashcardsByIds(itemIds: ["$card"]) { isMarked } }""")
        .path("flashcardsByIds[0].isMarked").entity(Boolean::class.java).get()

    mark(student).path("markFlashcard.isMarked").entity(Boolean::class.java).isEqualTo(true)
    assertThat(isMarked(student)).isTrue()
    assertThat(isMarked(userInCourse(course))).isFalse()
    mark(userInCourse(UUID.randomUUID())).failsWith("no access to course")
}
```

Then list `markFlashcard` in `AccessScenario`, in `forMembers()`. The scenario fails until you do.

```bash
./gradlew :modules:flashcard:test
./gradlew :app:test --tests '*AccessScenario' --tests '*SchemaCoverageTest'
```

## 5. The page

1. Run `pnpm merge-schema` in `frontend`. Now the queries know the new field.
2. Add `isMarked` to the fragment of the component that shows the card.
3. Send the mutation with `useRequest`, see [Requests](frontend.md#requests). Ask for `itemId` and `isMarked` in its answer.
4. Look at the page as described in [Testing](testing.md#frontend).

## Other steps you may need

### A setting

Let administrators decide with a constant and one line in the `SettingsContribution` of the module:

```kotlin
val MARKS = BooleanSetting(
    "flashcard.marks.enabled",
    "Marks",
    "Students can mark flashcards for later.",
    default = true,
    overridableInCourse = true,
    public = true,
)
```

- `settings.get(MARKS, courseId)` reads it. Throw `FeatureDisabledException` if it is off.
- `overridableInCourse` lets every course choose. `public` lets the web application read the setting.
- It appears in the administration by itself. Label and description are what administrators see, so write them for them.
- Update the reference: `UPDATE_DOCS=1 ./gradlew :app:test --tests '*SettingsReferenceTest'`

What only operators may decide, such as addresses and secrets, is a property instead, see rule 8 in [Backend](backend.md#rules).

### A limit

Every limit can be changed. Where depends on who would want to:

| The limit is about | It is | Example |
|---|---|---|
| costs, storage, fairness: something an administrator decides while people work | an `IntSetting` | tokens in a day, pushes in a minute |
| the machine, or the protection of the process | a property, with a comment for each: it becomes the text in the [reference](../reference/environment.md) | memory of a push, requests at the same time |
| a format, a protocol, or a hole if somebody changed it | a constant, with a line that says why | length of a commit id |

```kotlin
val ROUNDS_PER_DAY = IntSetting(
    "flashcard.rounds-per-day",
    "Rounds of a user in a day",
    "What happens to people when the limit is reached.",
    default = 100,
    range = 5..100_000,
    zeroMeansNoLimit = true,
)
```

- The range begins where people can still work, so that a typing error locks nobody out. `zeroMeansNoLimit` allows 0 in addition.
- `settings.isReached(ROUNDS_PER_DAY, used)` compares, and knows about the 0.
- Read the value where you need it, each time. Then a change acts at once, also for those who are waiting. Don't keep it in a field.
- If a course needs its own value but lecturers must not raise the costs, set `courseValueBySuperUserOnly`.
- Test it with another value than the default.

### An event

If other modules should react, publish one. See [Events](events.md).

### The user guide

Describe what users see in the [guide](../guide/index.md), in the same pull request.
