# Suggestions

The platform suggests what to do next: as "Next up" at the top of a course, as "Up next" on the page of the chapters, and on the dashboard.
Suggestions are based on dates and on the structure of the course. They use neither skill levels nor AI.

## What can be suggested

A content is a candidate if

- it is in a stage, and is [open](course-structure.md#when-a-content-is-open) for the student, **and**
- it is not learned yet, or it is due for [repetition](spaced-repetition.md).

Contents that are in no stage are never suggested.

## The order

Candidates are sorted by these rules. A later rule only decides between contents that are equal by the earlier ones.

1. Required contents before optional ones.
2. Fewer days left before more. The date is the suggested date, or the date of the next repetition for learned contents. Late contents
   have a negative number, so the oldest comes first.
3. New contents before repetitions.
4. More reward points before fewer.

### Example

Today is 10 January.

| Content | | Date | Points | Place |
|---|---|---|---|---|
| Quiz "Styles" | new, required | 8 January | 10 | 2 |
| Video "Hexagonal architecture" | new, required | 12 January | 30 | 3 |
| Flashcards "Vocabulary" | repetition, required | 5 January | 20 | 1 |
| Quiz "Patterns" | new, required | 12 January | 10 | 4 |
| Slides "History" | new, optional | 2 January | 50 | 5 |

The flashcards come first, because they have waited longest. Video and second quiz have the same date and are both new, so the points decide.
The slides are optional and come last, although their date passed first.

## Suggestions for a kind of skill

Lecturers give each assessment one or more skill types, the levels of [Bloom's taxonomy](skills.md). Developers can ask for suggestions
with certain skill types only (`Course.suggestions(amount, skillTypes)`). Then media are left out, because they have none. The application
does not use this at the moment.

## What this means for a course

- **Suggested dates steer the suggestions**, so they should follow the lectures.
- Mark as required what everybody has to do. A required repetition whose date has passed comes before every optional content.
- A content you don't want to be suggested can be left outside of the stages. It is still open to students and still counts for
  [completing the chapter](progress.md#completed).

## In the code

`SuggestionService.kt` in the module `content`.
