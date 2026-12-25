# Modules

The core has 13 modules. A module owns its data: other modules reach it through an interface or an event, never through its tables.
Why this is so is in [Architecture](../architecture.md#inside-the-core).

| Module | Owns | Interface for others |
|---|---|---|
| [user](user.md) | Nicknames, preferences, access to Keycloak | `UserApi` |
| [course](course.md) | Courses, chapters, memberships | `CourseApi` |
| [content](content.md) | Contents, sections, stages, items, skills, progress | `ContentApi`, `LearningProgressApi`, `UserContentApi` |
| [media](media.md) | Files, submissions, forum | `MediaApi` |
| [quiz](quiz.md) | Questions, correction | `QuizApi` |
| [flashcard](flashcard.md) | Cards, repetition of cards | |
| [assignment](assignment.md) | Exercise sheets, grades, UML exercises | `AssignmentApi` |
| [programming](programming.md) | Git server, builds, automatic grading | `ProgrammingApi` |
| [skilllevel](skilllevel.md) | Levels of skills | `SkillLevelApi` |
| [reward](reward.md) | Health, fitness, growth, strength, power | |
| [gamification](gamification.md) | Points, achievements, quests, items, leaderboards | `GamificationApi` |
| [notification](notification.md) | Notifications | |
| [ai](ai.md) | Texts for the search, tutor, hints | `AiApi` |

What all of them use is in [platform](platform.md).

## How a result spreads

```mermaid
flowchart TB
  work[quiz, flashcard, assignment,<br/>programming, media]
  follow[skilllevel, reward,<br/>gamification]
  work -->|ContentProgressedEvent| content
  content -->|UserProgressUpdatedEvent| follow
  follow -->|NotificationEvent| notification
```

`content` is in the middle: it alone decides what counts as learned and what is open for a student. The modules above it
report a result and nothing else.

## Inside a module

There is no fixed structure. A small module is a handful of files in one package. A large one has packages by topic, such as
`git`, `build` and `grading` in `programming`. These names are common:

| Name | Content |
|---|---|
| `XxxController` | Queries, mutations and fields |
| `XxxService` | Rules and transactions |
| `XxxEntity`, `XxxRepository` | Tables |
| `XxxMapping`, `Mapping` | Entity to DTO |
| `XxxSettings` | [Settings](platform.md#settings) for administrators |
| `XxxListener` | Reaction to [events](../events.md) |

The database schema has the name of the module, the GraphQL files are in the folder of this name, and the tests are in the module.
