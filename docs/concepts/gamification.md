# Gamification

Game elements reward what students do and offer them something to aim for. All of them are optional: administrators
switch each one on or off, and every person can opt out.

| Element | What it rewards | More |
|---|---|---|
| Experience points and levels | Learning, exercises, helping others | [Experience](experience.md) |
| Achievements | Reaching a goal in a course | [Achievements and quests](achievements-quests.md) |
| Daily quests | Doing something useful today | [Achievements and quests](achievements-quests.md#daily-quests) |
| Coins, items, lottery | Quests, achievements, submissions | [Items and lottery](items.md) |
| Leaderboards | Good results in the first attempt | [Leaderboards](leaderboards.md) |
| Tutor widget | A message from the tutor about recent work | [below](#the-tutor-widget) |

[Reward scores](reward-scores.md) are related, but separate: they describe how a student is doing in a course, and have
their own switch.

## What belongs to a course

Achievements, quests, login streaks and leaderboards exist in each course separately. Experience points, coins, items and
the player type belong to the person and are the same everywhere.

## Who decides

1. **The platform.** [Gamification](../reference/settings.md#gamification-enabled) is the master switch. Each element has one of its own.
2. **The course.** Lecturers can switch elements off in their course, but not on if the platform has them off. Items, the lottery and
   player types can't be switched per course, because they belong to the person.
3. **The person.** In the settings under "Gamification":

| Choice | Effect |
|---|---|
| On, adapted to me | Quests and widgets follow the [player type](player-types.md) and the feedback given |
| On | The same mix for everybody with this choice |
| Off | Game elements disappear, nothing is collected, and others no longer see the person on leaderboards |

New users start with "On, adapted to me", unless the
[default for new users](../reference/settings.md#user-default-gamification) is changed.

Switching off never deletes anything. What was collected is there again when it is switched on. What happens in the meantime
is not counted later.

## What cannot be earned twice

Every reward for something that can be finished is given once: a stage, a chapter, a course, a media record, a passed
exercise, a submission. Quizzes and flashcards give experience points again when they are due for
[repetition](spaced-repetition.md), because that is when practising helps most. What can be repeated at will is limited per
day, for example posts in the forum. So a script is not worth more than learning.

Anonymous posts in the forum earn nothing. The points would show who wrote them.

## Those who teach

Tutors and administrators of a course can try out everything in it, and see quests and achievements as students do. But in this
course they get experience points only for the forum, and no coins or items for its quests, achievements and submissions. They know the
solutions and can add contents and grade themselves, and what they would collect counts in all courses. In courses they attend as
students they collect like everybody else.

## The tutor widget

One of the widgets on the overview of a course shows the tutor with a short message about the student's recent work. A
language model writes it. The message is renewed when there was new activity, at most every
[20 minutes](../reference/settings.md#gamification-tutorWidget-refreshMinutes). Without AI a fixed text appears, which can be changed
for each course.

## In the code

The module `gamification` listens to the events of other modules (`GamificationListener.kt`) and decides about every reward
itself. It counts each event once, however often it arrives. Nothing in the other modules depends on it.
