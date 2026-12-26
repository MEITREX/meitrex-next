# Permissions

Three things decide what a user may do.

| Source | Values | Kept in |
|---|---|---|
| Role on the platform | `course-creator`, `super-user` | Keycloak, comes with the token |
| Role in a course | `STUDENT`, `TUTOR`, `ADMINISTRATOR` | Module `course` |
| State of the course | published, start, end | Module `course` |

The roles in a course build on each other: an administrator may do what a tutor may. Students can open a course only while
it is published and running. Tutors and administrators of the course always can. A super user passes every check. The user
guide says what this means [for people](../guide/administrator/users-and-roles.md).

## Check access

`LoggedInUser` carries roles and memberships. Take it as a parameter and use the functions of `platform.security`:

```kotlin
currentUser.requireAccessToCourse(courseId)                                   // members, also students
currentUser.requireAccessToCourse(courseId, UserRoleInCourse.TUTOR)           // those who grade
currentUser.requireAccessToCourse(courseId, UserRoleInCourse.ADMINISTRATOR)   // those who change the course
currentUser.requireGlobalPermission(LoggedInUser.RealmRole.COURSE_CREATOR)    // whoever may create courses
currentUser.requireGlobalPermission()                                         // super users only
```

They throw `NoAccessToCourseException` or `MissingGlobalPermissionsException`. `hasAccessToCourse` returns a Boolean instead.
Use it to leave out parts of an answer.

## Rules

- **Take the course from the database, not from the request.** Load the object, then check the course it belongs to. An id
  from the client can name an object of another course.
- **Check nested objects again.** A mutation such as `mutateQuiz(assessmentId) { removeQuestion(id) }` checks the quiz first.
  The nested fields must then make sure that the question belongs to this quiz. Modules use a small parent class for this,
  for example `FlashcardSetChange`, which exists only after the check.
- **Access to a course is not access to its contents.** Stages and chapters can be locked. Ask
  `ContentApi.isAvailableToBeWorkedOn` before students see or answer something, for a list `contentIdsAvailableTo`. Leave out the text, the
  structure and the points; name, type and date may be shown.
- **Files have their own rule.** A student gets a media record only through an open content that shows it: see
  [media](modules/media.md#who-gets-a-file). Other modules ask `MediaApi.recordIdsOpenTo`.
- **Hide solutions in the answer, not in the web application.** Students can read everything the API sends.
- **Functions in `XxxApi` don't check.** They have no user. The caller has checked already.
- **Listeners don't check.** The event reports something that was allowed.
- Notifications, chats with the tutor and the result of the player type survey are private. Not even super users read those of others.
- Level, items and achievements of others are for people who share a course with them (`ProfileAccess`).

## Tests

`AccessScenario` calls each operation of the schema with people who must not use it, such as a student and a tutor of another
course. Then it compares the data to make sure that nothing has changed. **A new operation makes this test fail until you
add it** to the list that says who may use it.
A second test asks every query, and every field below it, as somebody who is in no course. **A new field that such a person can
reach makes it fail until you add it** to `STRANGERS_SEE` or `STRANGERS_MISS`.
The fields of grouped mutations such as `mutateQuiz` are tried by themselves, those of `mutateUmlExercise` have to be listed.

Add a test in the module as well, for the cases only the module knows, such as locked contents.

## Other entrances

| Address | Who gets in |
|---|---|
| `/graphql`, `/graphql-ws` | Users with a token of Keycloak. Only tokens of the clients in `MEITREX_OIDC_CLIENTS` count, by default `frontend` |
| `/git` | Git clients with a [token](../design/programming-exercises.md#_4-git-server) made for one exercise |
| `/internal/build-agent` | Build agents with the shared secret |
| Object storage | Whoever has a signed address, until it expires |
