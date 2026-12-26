# notification

Stores messages for users and shows them in the web application at once.

| | |
|---|---|
| API | [Notifications](../../reference/graphql/notification.md) |
| Settings | [Which sources, how long](../../reference/settings.md#notifications) |
| Listens to | `NotificationEvent`, `NotificationsWithdrawnEvent`, deletion of courses, contents and users |

## Send one

Publish a `NotificationEvent` with title, text, link and either a list of users or a course. This module does the rest:

- With a course and no list, all members get it. Students are left out while the course is closed to them, because the link would lead nowhere.
- Users who have switched off this kind don't get it.
- Administrators and courses can switch off whole sources.

A new source is a value in `ServerSource`.

**Mentions, answers and grades** (`MENTION`, `REPLY`, `GRADE`) name the users. Of these only members who can open the course now
get the message. For grades use `GradeNotifications`, so that all modules say the same.

- **Never put into the text** who has written a post, or how many points somebody got. An author can be anonymous, and others can see
  the screen.
- `mergeKey`: unread messages of a source with the same key are one entry. It has the title `mergedTitle` with the number for `#`, and
  the link of the oldest one. What is read doesn't count again.
- `objectId`: what the message is about. If that is gone, publish a `NotificationsWithdrawnEvent`, for everybody or for some users.
- `otherwise`: another message for those who don't want this one. Who has switched off mentions still hears of an answer.
- Leave out what users see at once, such as the result of a quiz or of their own push.

## Who tells what

| Module | Message |
|---|---|
| `media`, forum | `ForumNotices`: mentions, answers, accepted answers. `media.forum_notice` says who was told of a post, so that an edit tells nobody twice. |
| `media`, submissions | The result of the newest hand-in was published, changed or taken back |
| `assignment`, sheets | `GradingRecorder`: a grading is complete, has changed, or is no longer complete |
| `assignment`, UML | `UmlGradingService`: points, provisional points, points confirmed, other feedback, evaluation failed |
| `programming` | `GradingService`: results of hidden tests, and points that staff have changed through tests or settings |

## Where things are

- `Notifier` decides who gets a message and stores it.
- `LiveNotifications` passes it to the browsers that are connected. PostgreSQL tells each replica about a new
  notification, so it doesn't matter which one has stored it.
- `NotificationRepository` uses plain SQL, because each operation works on many rows.

## Good to know

- Notifications are private. Not even super users read those of others.
- The list for the browser holds the newest unread and the newest read ones, with a limit for each.
- A nightly job deletes old ones and those that nobody keeps.
- Entries are put together when they are read. So nothing has to be counted again when one of the messages is withdrawn.
- Events can arrive in another order. A withdrawal is therefore remembered for three days in `notification.withdrawal`, and a message
  that was published before it is dropped. The key for a single user is a hash and not the id.
- There are no e-mails.
