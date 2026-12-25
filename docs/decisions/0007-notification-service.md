# 0007: Events create notifications

**Date:** 14 May 2025  
**Status:** Kept, as a module instead of a service

## Context

Users should learn about things that happen in different parts of the platform: new material, a finished evaluation, an achievement. The notification
service creates a notification for each, shows it, and keeps it until the user deletes it.

## Options

- **A:** The other services send information about what happened to the notification service.
- **B:** The notification service asks the others again and again whether something has happened.

## Decision

Option A. Work is only done when there is something to do. With option B the others would have had to store each event until somebody asks for it.

The price is that whoever builds something new has to remember to send the event.

## Consequences

- The module `notification` still works this way: another module publishes a `NotificationEvent` with title, text, link and recipients, or with a
  course instead of recipients.
- The recipients decide themselves which notifications they want. Administrators choose
  [which sources](../reference/settings.md#notification-sources) may send any.
- An event is stored in the database before it is delivered, see [0010](0010-modular-core.md). So a notification is not lost if the application restarts at the wrong
  moment, and one that is delivered twice is shown once.
- Notifications are now also deleted [after a year](../reference/settings.md#notification-retention-days).
