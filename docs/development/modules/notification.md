# notification

Stores messages for users and shows them in the web application at once.

| | |
|---|---|
| API | [Notifications](../../reference/graphql/notification.md) |
| Settings | [Which sources, how long](../../reference/settings.md#notifications) |
| Listens to | `NotificationEvent`, deletion of courses |

## Send one

Publish a `NotificationEvent` with title, text, link and either a list of users or a course. This module does the rest:

- With a course and no list, all members get it. Students are left out while the course is closed to them, because the link would lead nowhere.
- Users who have switched off this kind don't get it.
- Administrators can switch off whole sources.

A new source is a value in `ServerSource`.

## Where things are

- `Notifier` decides who gets a message and stores it.
- `LiveNotifications` passes it to the browsers that are connected. PostgreSQL tells each replica about a new
  notification, so it doesn't matter which one has stored it.
- `NotificationRepository` uses plain SQL, because each operation works on many rows.

## Good to know

- Notifications are private. Not even super users read those of others.
- The list for the browser holds the newest unread and the newest read ones, with a limit for each.
- A nightly job deletes old ones and those that nobody keeps.
- There are no e-mails.
