# Concepts

These pages explain how learning works in MEITREX: what the platform counts, how it calculates, and what follows from it.
They are for lecturers who want to know what is behind the numbers, for researchers and for developers.

How to do something is in the [guide](../guide/index.md). All settings with their defaults are in the
[reference](../reference/settings.md). The pages here name the settings that change a rule.

## From an attempt to the numbers

Everything starts when a student finishes working on a content: a round of a quiz, a set of flashcards, a graded
exercise sheet, a video marked as understood. The platform stores the attempt, and each part works out its own numbers from it.

```mermaid
flowchart LR
  A[Attempt] --> P[Progress<br/>learned, next repetition]
  P --> O[Next stage opens]
  P --> S[Suggestions]
  P --> R[Reward scores]
  P --> K[Skill levels]
  P --> G[Points, quests,<br/>leaderboards]
```

These numbers do not influence each other, with three exceptions: suggestions follow the dates of repetition, fitness
follows them too, and some daily quests look for weak skills.

## Pages

| Question | Page |
|---|---|
| What are courses, chapters, contents, items and skills? | [Domain model](domain-model.md) |
| When can a student open something? | [Course structure](course-structure.md) |
| When does something count as learned? | [Progress](progress.md) |
| When does a content come back? | [Spaced repetition](spaced-repetition.md) |
| How is a skill level calculated? | [Skills and Bloom's taxonomy](skills.md) |
| What do health, fitness, growth and power mean? | [Reward scores](reward-scores.md) and [worked examples](reward-score-examples.md) |
| Which game elements are there? | [Gamification](gamification.md) |
| How does gamification adapt to a person? | [Player types](player-types.md) |
| What is suggested next? | [Suggestions](suggestions.md) |
| How are UML diagrams evaluated? | [Evaluation of UML diagrams](uml-evaluation.md) |
| Where does the tutor get its answers? | [Answers of the tutor](tutor-answers.md) |
| What is removed when something is deleted? | [Deleted data](deletion.md) |

## Things to know when you read the numbers

- **Days** are those of the server's clock.
- **Correctness** is a number from 0 to 1. For a quiz it is the share of correct answers, for graded work the share of the
  points, for flashcards the share of known cards.
- Tutors and administrators can work on contents too. They collect progress and points like students.
- The numbers come from a single student's own attempts. Two things use the answers of others: the difficulty of an
  item, and the average in a course, which appears only from five participants on.
