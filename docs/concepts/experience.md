# Experience points and levels

Experience points (XP) are collected over all courses. They never decrease and can't be spent.

## What gives points

| Cause | XP |
|---|---|
| Course completed | 500 |
| Chapter completed | 200 |
| Exercise sheet, test, programming or UML exercise passed | 80 |
| Own reply to a question of somebody else that another person accepted as the answer | 80 |
| Achievement | 30 |
| First graded submission of an exercise | 30 |
| Each task of a submission with at least half of the points | 30 |
| Stage completed | 20 |
| New thread, or a reply in a thread that is not a question | 20 |
| Each question of a quiz, when it is passed | 2 |
| Each new or due card of a finished round of flashcards | 2 |
| Each minute of a video or page of a document | 2 |

- Everything counts once. Only a [quiz](spaced-repetition.md#assessments) and a [flashcard](spaced-repetition.md#flashcards) count
  again whenever they are due for repetition. Further rounds in between are good practice, but give no points. When something is "completed" is explained in
  [Progress](progress.md#completed).
- A passed quiz gives points for all its questions, also for those answered wrong. A failed quiz gives none.
- A reply to a question gives no points by itself, only when it is accepted.
- A media record of a content counts when it is marked as understood, once, even if it is used in several contents or courses. If its length
  is not known, it counts as one minute or page. At most [500 minutes and pages](../reference/settings.md#gamification-xp-selfReportedPerDay) of a
  day count, and as many flashcards.
- Of the posts and of the accepted answers of a day, the first
  [10 of each](../reference/settings.md#gamification-contributionsPerDay) count.
- Daily quests give coins, not XP.
- Tutors and administrators of a course [get points only for the forum](gamification.md#those-who-teach) there.

Administrators can change every number for the platform, see
[Gamification settings](../reference/settings.md#gamification).

## Levels

Each level takes a little more than the one before:

```text
points from level n − 1 to level n = 600 × log₁₀(n / 2 + 1)
```

| Level | XP needed in total | XP since the level before |
|---|---|---|
| 1 | 106 | 106 |
| 2 | 287 | 181 |
| 3 | 526 | 239 |
| 5 | 1,138 | 326 |
| 10 | 3,222 | 467 |
| 20 | 8,838 | 625 |
| 30 | 15,653 | 722 |
| 40 | 23,284 | 793 |

Everybody starts at level 0. The [highest level](../reference/settings.md#gamification-xp-maxLevel) is 40. Points are still counted
after it. The factor 600 is the setting [Level difficulty](../reference/settings.md#gamification-xp-levelWeight): 300 makes every
level take half as many points. Levels are calculated from the points, so a new value applies to everybody at once.

## Example

A student works through the first stage of a chapter: a video of 14 minutes, slides with 30 pages and a quiz with 8 questions,
passed at the second attempt.

| Step | XP |
|---|---|
| Video | 14 × 2 = 28 |
| Slides | 30 × 2 = 60 |
| Quiz, failed | 0 |
| Quiz, passed | 8 × 2 = 16 |
| Stage completed | 20 |
| Together | 124, which is level 1 |

## Who sees them

The own level is on the profile and in a widget. Others see it on leaderboards and on the profile if they are in a common course,
as with [items](items.md#who-sees-them). For people who have switched gamification off, others see level 0.
