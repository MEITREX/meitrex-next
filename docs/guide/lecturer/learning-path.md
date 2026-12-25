# Build the learning path

A course has **chapters**, chapters have **sections**, and sections have **stages**. Stages hold the contents. This order is
what students follow.

```mermaid
flowchart LR
  C[Chapter: Design] --> S1[Section: Modules]
  C --> S2[Section: Patterns]
  C --> O[Other contents]
  S1 --> T1[Stage 1: slides, quiz]
  T1 --> T2[Stage 2: exercise]
```

A chapter often covers one or two weeks, a section one topic, and a stage one sitting.

## Chapters

Select **Add chapter**. Enter a title, a description, and dates:

- **Start date**: the chapter opens for students on this day. Before, they only see its title.
- **Suggested start and end date**: when students should work on it. They are only a recommendation.

The menu of a chapter lets you edit, move and delete it. **Deleting a chapter also deletes its contents.**

## Sections and stages

Open a chapter and select **Add section**, then **Add stage** in the section. A dialog opens in which you choose the contents
of the stage.

![Dialog with the contents of a stage, each required or optional](/guide/stage-dialog.webp)

A content can be in one stage only. If you delete a section or a stage, its contents stay in the chapter.

Students don't see stages that are empty.

## Required or optional

For each content of a stage you decide:

- **Required**: students must finish it before the next stage opens.
- **Optional**: it is an offer and holds nobody up.

Make few things required. One required quiz at the end of a stage is often enough. A stage without required contents never
holds anyone up.

Be careful with contents that students can't finish alone: a [submission](submissions.md) is only done when somebody has graded it. Make it
optional, or put it into the last stage.

::: tip
You don't want an order at all? Switch **Work on stages in order** off in the [settings of the course](course-settings.md).
:::

## Contents without a stage

New contents that you create outside a stage appear under **Other contents**. Students can open them at any time while the
chapter is open, but MEITREX never suggests them as the next thing to do. **Add to a stage** moves them onto the path.

## Change the order

The menu of each content has **Move up**, **Move down**, **Move to another stage** and **Remove from stage**. Removing doesn't
delete the content.

## More

[Course structure](../../concepts/course-structure.md) has the exact rules, also for changes while the course is running.

## Next

[Create contents](contents.md).
