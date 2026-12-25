# content

The centre of the platform. It holds what a course consists of, what each student has done with it, and what is open to them.

| | |
|---|---|
| API | [Contents](../../reference/graphql/content.md) |
| Concepts | [Course structure](../../concepts/course-structure.md), [Progress](../../concepts/progress.md), [Spaced repetition](../../concepts/spaced-repetition.md), [Suggestions](../../concepts/suggestions.md) |
| Called by others through | `ContentApi`, `LearningProgressApi`, `UserContentApi` |
| Listens to | `ContentProgressedEvent`, changes of courses, chapters and items |

## Where things are

| Class | Task |
|---|---|
| `ContentService`, `SectionService` | Contents with items and skills; sections and stages |
| `ProgressService` | Stores attempts, publishes what follows from them |
| `LearningRules` | Which contents are learned, which stages are open, when a content is due again. Pure functions, tested alone |
| `SuggestionService` | What to do next |
| `LearningLoaders` | Loads the state of a student in a course once per request |
| `CourseFieldsController` | Fields this module adds to courses and chapters |
| `LinkFieldsController` | Links from objects of other modules back to their content or item |

## Good to know

- **Half of every assessment is here.** The other half, with questions, cards or grades, is in another module under the same id.
  The other module creates both, see [An assessment](../deletion.md#an-assessment).
- Availability, progress and suggestions depend on the user. The DTO holds neutral values, and resolvers replace them. If
  you use a DTO from `ContentApi`, don't read these fields. `UserContentApi` returns contents as one user sees them.
- What a student has learned stays open, even if a later change of the course locks its stage or chapter.
- The log of attempts only grows. One success marks a content as learned for good, so report a success only when it can't be taken back.
- Contents of a course are visible to members only, although the course itself is visible to all.
- A course page asks for a lot at once. `CoursePageScenario` checks that the number of statements doesn't grow with the course.
