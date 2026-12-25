# Course structure

A course is divided into chapters, a chapter into sections, a section into stages. Chapters follow the calendar, stages
follow the student. Sections of a chapter are independent of each other, so students choose their own order between them.

```mermaid
flowchart TD
  subgraph Chapter
    subgraph SA[Section: Architectural styles]
      A1[Stage 1] --> A2[Stage 2] --> A3[Stage 3]
    end
    subgraph SB[Section: Quality]
      B1[Stage 1] --> B2[Stage 2]
    end
  end
```

An earlier concept allowed any graph of contents. The first developers decided against it, because such a graph is
hard to create, hard to maintain and hard to read for students. With stages, every decision about "what comes next" stays
within one section.

## When the course is open

Students can open a course if it is published and today lies between its start and its end. Tutors and administrators
always can.

## When a chapter is open

A chapter is closed for students until its **start date**. The end date does not close it: students can still work on its
contents afterwards. Members are notified when a chapter opens, unless
[Announce opened chapters](../reference/settings.md#course-chapters-announce-start) is off.

The suggested start and end date of a chapter are only shown.

## When a stage is open

Stages of a section open one after the other. A stage is open when all **required** contents of the stage before it are
[learned](progress.md). If that stage has no required contents, the nearest earlier stage with some counts.

| Stage | Required contents | Learned | Open |
|---|---|---|---|
| 1 | Slides, video | both | yes |
| 2 | Quiz | no | yes, because stage 1 is finished |
| 3 | none, only optional ones | | no, the quiz is missing |
| 4 | Exercise sheet | no | no, stage 3 requires nothing, so the quiz of stage 2 counts |

Optional contents never hold anybody up.

With the setting [Work on stages in order](../reference/settings.md#content-stages-inOrder) off, all stages of an open chapter are open.

## When a content is open

- It is in an open stage of an open chapter.
- Or it is in no stage and its chapter is open.
- Or the student has learned it before. It then stays open even if the lecturer changes the order later.

Tutors and administrators are not held up by the start date of a chapter. The order of stages applies to their own
progress as well, but they can open every content for preparation and grading.

A submission or a programming exercise can have a due date of its own. After it the content is still open, but accepts nothing.

## Changing a course while it runs

- A stage only holds contents of its own chapter. Moving a content to another chapter takes it out of its stage.
- A content is in one stage at most. Adding it to a second one moves it.
- A new required content closes later stages again for those who had passed. What they have learned stays open.
- Deleting a section or a stage keeps its contents. They are then in the chapter without a stage, and are no longer
  [suggested](suggestions.md).
