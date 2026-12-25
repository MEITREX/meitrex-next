# Progress

## Attempts

Whenever a student finishes working on a content, the platform stores an attempt: success or not, correctness, number of
hints, and the time it took, if it is known. Attempts are only ever added. A better or worse result later does not
change an earlier one.

## What counts as an attempt

| Content | An attempt is | Success |
|---|---|---|
| Media | All its media records are marked with "Mark as understood" | Always |
| Quiz | A submitted round | At least the required number of correct answers |
| Flashcards | Every card of the set answered once since the last round | Always, however many cards were known |
| Exercise sheet or test | A complete grading, and every change of it | The required share of the points |
| Programming exercise | A new result with another share of the points | The required share of the points |
| UML exercise | An evaluation or a grade for the latest solution | The required share of the points |
| Submission | A grade marked as passed or failed | The tutor decides |

Some details matter for the numbers:

- A media content counts **once**. Marking a file again only renews its date.
- If a quiz draws fewer questions than it requires correct answers, all drawn questions must be correct.
- A programming exercise with tests that are hidden until the due date counts only when these are released. Success can't
  be taken back, so a provisional result is not reported.
- An exercise sheet or test counts as soon as everything in it is graded, not before. If a grade is corrected, or a lecturer changes the exercises or
  the required share and the result changes with it, that is a new attempt.

## Learned

A content is **learned** once it was finished with success. It stays learned, even if a later attempt fails. This is
deliberate: a repetition that goes wrong should not lock stages that were already open. It brings the content back sooner
instead, see [Spaced repetition](spaced-repetition.md).

## Completed

| Unit | Completed when |
|---|---|
| Stage | All **required** contents are learned |
| Chapter | **All** contents are learned: optional ones too, and those in no stage |
| Course | All contents of all chapters are learned |

Completion gives [experience points](experience.md), once for each stage, chapter and course.

The platform checks for completion when a content is learned for the first time. Deleting the last open content of a
chapter therefore completes nothing. A stage without required contents is never reported as completed.

::: tip For lecturers
An optional content nobody works on keeps the chapter from being completed for everybody, and with it the achievement
"A First Start", if it is in the first chapter. Leave out what you don't expect anybody to do.
:::

## Percentages

The progress of a course or a chapter is the number of learned contents divided by the number of all contents. Every
content counts the same, whatever its points. The progress of a stage is the same for its required contents. Where there is
nothing to learn, progress is 100 %.

The score [growth](reward-scores.md#growth) shows the progress of a course weighted by reward points.

## In the code

The module `content` stores progress (`ProgressService`). Other modules report an attempt with a `ContentProgressedEvent`;
after storing it, `content` publishes a `UserProgressUpdatedEvent` that adds the number of the attempt and the skills of
each item. Attempts that arrive twice are recognised by their event id. See [Events](../reference/events.md).
