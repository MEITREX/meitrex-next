# Deleted data

This page lists what happens to data when something is deleted, and what stays. Deleting can't be undone, except from a
[backup](../operations/kubernetes.md#backup).

A deletion runs through the platform as a chain of events. The object itself disappears at once, data in other modules usually
within seconds. If a step fails, it is repeated for about a day.

## A course

| Deleted | Kept |
|---|---|
| Chapters, sections, stages, contents, items, skills | Experience points, coins and items of the members |
| Memberships, settings of the course | [Media records](#a-media-record): they belong to the person who uploaded them |
| Attempts and progress, reward scores, skill levels | [Abilities](skills.md#how-a-level-is-calculated) on the levels of the taxonomy, since they cover all courses |
| Quizzes, flashcards, exercise sheets, UML solutions | Chats with the tutor, until they are deleted by age or by their owner |
| Programming exercises with all repositories and results | The use of AI in numbers, without text, for 90 days |
| Submissions with their files | |
| The forum with all posts | |
| Achievements, quests, login streaks, leaderboards | |
| Notifications of the course | |

## A chapter or a content

Deleting a chapter deletes its sections and contents. For each deleted content these are deleted for **all** students: attempts, progress, answers,
submissions, repositories, grades, notifications about grades, and the text for the search.

These stay:

- Reward scores that were reached, and their history. Growth is corrected with the next attempt.
- Skill levels, unless the skill is no longer used by any item. Then it is deleted with all its levels.
- Points, coins, completed quests and achievements, places on leaderboards.
- Forum threads about the content, without the link to it.
- Media records linked to it.

## A section or a stage

Only the structure is deleted. The contents stay in the chapter, with all progress.

## A question, card or exercise of an assessment

Answers and grades for it are deleted. Skill levels and earlier attempts stay. The result of an exercise sheet is calculated again without the deleted
exercise. If it changes, it counts as a [new attempt](progress.md#attempts).

## A media record

The file, its converted PDF, its text and pictures for the search, and who has marked it as understood are deleted. Contents that used it stay, with one file
less, and so does the progress on them. Answers of the tutor that cite it keep their text, but the source can no longer be opened.

## Leaving a course

Whether students leave or are removed, **only the membership is deleted at first**. Their access to the repositories of
programming exercises ends at once, and they no longer appear on leaderboards and the scoreboard.

What they did in the course, including their grades, is deleted
[90 days later](../reference/settings.md#course-former-members-keep-days), during the night. Lecturers can change this time for
their course; with 0 days it is the next night. Whoever joins again before that finds everything as it was. Lecturers who
still need the grades of people who left have to save them before that.

| Deleted | Kept |
|---|---|
| Attempts and progress, answers, grades, reward scores, skill levels of the course | [Abilities](skills.md#how-a-level-is-calculated) on the levels of the taxonomy, since they cover all courses |
| UML solutions and submissions, with files, names and results | Exercises, and files that lecturers attached to them |
| Repositories, results and build logs of programming exercises | |
| Achievements, quests, login streaks, points on leaderboards, recommendations | Experience points, coins, items and the player type, since they cover all courses |
| Chats with the tutor about the course, feedback of the tutor | Chats that were started without a course; for one day how much AI the person used there, as a number without the course, because it counts towards their [daily limit](../guide/administrator/ai.md#limits-and-costs) |
| Votes in the forum, the name on own posts | [Posts](#posts-in-the-forum), without their author |

Whoever joins again after that starts from the beginning.

## A user

A user is deleted with everything that is stored about them

- by an administrator of the platform (`super-user`),
- by themselves, if [the installation allows it](../reference/settings.md#user-self-deletion). This is off by default,
- [30 days](../reference/settings.md#user-missing-accounts-keep-days) after their account has disappeared from Keycloak. If it
  comes back before that, nothing is lost.

It takes effect at once: whoever is still signed in is refused with their next click. The rest usually follows within a minute.

These are deleted in all courses, in addition to what goes when somebody [leaves a course](#leaving-a-course):

- memberships, nickname, preferences and notifications
- level, coins, items, player type and all abilities
- all chats with the tutor, and the copy of the latest submitted code that the tutor reads. An answer that is being written at
  that moment is not stored
- [media records](#a-media-record) that no course uses, with their files, and the tokens for git

The account in Keycloak is deleted too, **if the installation allows it**. If the accounts come from a directory of the
university, they usually stay. The person can then sign in again after about a day and is new to MEITREX.

These stay, without the person:

- **Posts in the forum**, see below.
- **Media records that a course uses.** The administrators of the course manage them. Without an owner, a record is deleted with its
  last course.
- **Work of tutors.** Points and comments they gave stay, but no longer say who gave them.
- **Statistics that name nobody**: the difficulty of questions, and the use of AI (time, course, model, tokens) for up to 90 days.

A course can lose its only administrator this way. A `super-user` can still manage it and add another one. Only those who delete
themselves are stopped until each of their courses has another administrator.

### Posts in the forum

Posts stay, so that others can still follow the discussion, but they no longer say who wrote them. Several anonymous posts of
one person can no longer be linked to each other. Mentions of the person lose the name. Votes are deleted, so scores can change.
Notifications never say who wrote a post, so there is no name in those that others got.

If a post itself is deleted, the notifications about it go too. The same is so for a grade that is taken back.

### What MEITREX does not find

- **Names in texts.** A name that somebody typed into a post, a comment, a title or the name of a file is not searched for.
- **Names in git.** Commits by lecturers in the template, the solution and the tests keep the name and the address set in git.
- **Workspaces in EduIDE.** They expire there, by default 14 days after the last use, or its operator deletes them by user name.
- **Backups and logs of the server.** They keep data until they are deleted themselves. See
  [Deleting people](../operations/kubernetes.md#deleting-people).

## What users can delete themselves

| Data | Remarks |
|---|---|
| Own forum posts | The first post only together with its thread and all replies |
| Own chats with the tutor | |
| Own notifications | |
| Files handed in for a submission | Until its due date |
| Nickname, preferences | Reset to the default |

If [the installation allows it](../reference/settings.md#user-self-deletion), users can also delete their whole account under
**Settings**, **Your data**. A `super-user` can only be deleted by another one. Single attempts, scores and the result of the player type survey
can't be deleted by users.

## Deleted by age

| Data | After |
|---|---|
| Chats with the tutor | [180 days](../reference/settings.md#ai-tutor-retention-days) without a new question |
| Feedback of the tutor after exercises | the same number of days |
| Notifications | [365 days](../reference/settings.md#notification-retention-days) |
| Build logs of programming exercises | [180 days](../reference/settings.md#programming-builds-log_days) |
| Use of AI in numbers | [90 days](../reference/settings.md#ai-usage-retention-days); who it was, after one day |
