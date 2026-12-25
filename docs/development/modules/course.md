# course

Courses, their chapters and who belongs to them. Almost every check of [permissions](../permissions.md) ends here, because
memberships decide what somebody may do.

| | |
|---|---|
| API | [Courses](../../reference/graphql/course.md) |
| Called by others through | `CourseApi` |
| Publishes | Changes of courses, chapters and memberships, notifications about chapters |

## Where things are

- `CourseService`, `ChapterService` and `MembershipService` change data.
- `CourseQueries` holds everything that only reads.
- `Filters.kt` turns filters and sorting of GraphQL into conditions of the database.
- `ChapterAnnouncer` looks every five minutes for chapters that have opened, and tells the members. Each chapter is
  claimed by the statement that finds it, so it is announced once, also with several replicas and after a time without
  service.

## Good to know

- Title, description and dates of a course are visible to everybody who is signed in, because people choose courses in a
  list. Everything inside needs a membership.
- The number of members is only for those who may open the course.
- A membership remembers what an administrator typed to add the person (`added_as`) until the person joins or reads the chapters.
  That counts as opening the course, so don't ask for chapters in a list of courses.
- Somebody who joins a course reads its chapters in the same request. The new membership is added to the running request by
  `addMembership`; without that the user would be refused.
- A course always keeps [one administrator](../../decisions/0024-last-administrator.md).
- Chapters are loaded together with their course, because the DTO contains it. Keep that when you write a query, otherwise
  every chapter costs a statement.
- Between the deletion of a chapter and that of its contents, a content can point to a chapter that is gone. `deletedChapter`
  stands in for it, so that the list still loads.
