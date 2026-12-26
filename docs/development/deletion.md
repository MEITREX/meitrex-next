# Deletion

Data about one thing is spread over modules: a quiz has a content in `content`, questions in `quiz`, levels in `skilllevel`
and vectors in `ai`. This page says how all of it goes away together. What is deleted and what stays, seen from outside,
is in [Deleted data](../concepts/deletion.md).

## The chain

```mermaid
flowchart TB
  A[course: deleteCourse] -->|CourseChangeEvent, ChapterChangeEvent| B[content: deletes sections and contents]
  A -->|CourseChangeEvent| C[media, gamification, reward,<br/>programming, notification, settings]
  B -->|ContentChangeEvent| D[quiz, flashcard, assignment, media,<br/>programming, reward, skilllevel, ai]
  D -->|ItemChangeEvent| E[content, skilllevel]
```

The module that owns an object deletes it and publishes an event with `CrudOperation.DELETE`. Every module that has stored
something about it listens and deletes its part.

## An assessment

An assessment has two halves with the same id. `content` holds the name, the chapter and the progress; `quiz`, `flashcard`,
`assignment`, `media` or `programming` holds the rest. There are two ways to delete it, and both end the same:

- **Through the owner**, for example `deleteFlashcardSet`: the module calls `ContentApi.deleteContent` in its own transaction
  and deletes its half. If one of them fails, both stay.
- **Through the content**, or with its chapter or course: `content` deletes its half and publishes `ContentChangeEvent`. The
  listener of the owner deletes the other one.

After the first way the event arrives too, and the listener finds nothing left to delete. That must not be an error.

## Files

Don't delete objects of the storage inside a transaction: if it is rolled back, the file is gone but the row is still there.
The module `media` has the bean `Disposal` for this. It writes down in the same transaction what has to go, and a job deletes
it afterwards. The module `programming` deletes git repositories right after the commit.

## When you add a table

1. Within the module, use a foreign key with `on delete cascade`. The database then does the work.
2. For ids of other modules there is no foreign key. Find out who publishes the deletion:

   | Your rows belong to | Listen to |
   |---|---|
   | Course | `CourseChangeEvent` |
   | Chapter | `ChapterChangeEvent` |
   | Content | `ContentChangeEvent` |
   | Item of an assessment | `ItemChangeEvent` |
   | Media record | `MediaRecordDeletedEvent` |
   | Skill | `SkillEntityChangedEvent` |
   | User | `UserDataDeletionEvent`, see [Users](#users) |

3. Delete with one statement for all ids. A deleted course can bring thousands of contents.
4. Think of late events. A result that was on its way may arrive after the deletion and must not bring rows back.
   `SkillLevelService` asks the module `content` whether the items still exist. `notification` remembers for three days what was
   withdrawn.
5. Decide whether the data should survive, and add that to [Deleted data](../concepts/deletion.md).

In `TeachingScenario`, the test "a deleted quiz or card set leaves nothing behind in any module" searches all tables for the
ids. It finds what you have forgotten.

## Users

Everything with a user id in it has to go when the user goes. Listen to `UserDataDeletionEvent`:

| Event | What your module does |
|---|---|
| `courseId` is null | Afterwards the id of the user is in no row of your module |
| `courseId` is set | Only the data of this course. **If the user is a member again, do nothing**: ask `CourseApi.membershipsInCourse` |

- Rows that others still need stay under the id `DELETED_USER`, for example posts. It has no name: `UserApi` answers null for it,
  and the interface shows a deleted user.
- What covers several courses, such as experience points, stays with an event for one course.
- Listeners run on their own, in any order, and may run twice. Don't rely on another module still having the user.
- The event for a whole user is sent again about a day later, for answers that were still on their way. So you don't have to
  remember who was deleted. The event for a course is sent once.
- Don't create rows just because somebody looks at something. A lecturer who opens the page of a deleted student would bring
  them back.
- Test with two users, for a course and for everything, and check that the data of the other one is still there.

Where it comes from:

```mermaid
flowchart LR
  A[super user, user,<br/>or account missing in Keycloak] --> B[user: AccountService]
  B -->|UserDataDeletionEvent, courseId null| D[every module]
  C[course: FormerMembers,<br/>some time after leaving] -->|UserDataDeletionEvent, courseId set| D
  B -->|if allowed| E[(Keycloak)]
```

The table `"user".account` knows everybody who has signed in or was added to a course. While `deleted_at` is set, the user is
refused with the code `ACCOUNT_DELETED`, because their token is still valid for some minutes. The row goes with the second event, a
day later, but not before Keycloak has deleted the account. `AccountJobs` repeats that until it works.

`DeletedUserScenario` searches all tables for the id. It finds what you have forgotten.
