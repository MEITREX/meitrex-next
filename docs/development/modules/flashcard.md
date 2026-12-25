# flashcard

Sets of cards, and when each student should see each card again. The smallest module with all layers, so it is a good one to
read first. [Add a feature](../adding-a-feature.md) uses it as its example.

| | |
|---|---|
| API | [Flashcards](../../reference/graphql/flashcard.md) |
| Concept | [Spaced repetition](../../concepts/spaced-repetition.md) |
| Settings | [Longest pause between two reviews](../../reference/settings.md#flashcards) |
| Publishes | `ContentProgressedEvent` when a set is finished |

## Where things are

- `FlashcardService` creates, changes and deletes sets and cards.
- `LearningService` stores whether a student knew a card and works out when it is due again.
- `SetAvailability` says whether a set is open for somebody.

## Good to know

- **Two rhythms.** Each card has an interval of its own here. The set as a whole has another one in `content`, like every other
  assessment.
- A set is finished when the student has learned every card once since the last time. That is a round. Its result goes to `content`; single
  cards don't. After 100 rounds of a set on one day nothing more is reported, so that a script cannot fill the tables of the modules that listen.
- Two reports of one student can arrive at the same time. A lock on the row of the set makes sure that the end of a round isn't missed.
- New cards are not due. `dueFlashcards` only lists cards that were learned before.
- For the search only the front of a card is published. Otherwise the search would show the answers.
