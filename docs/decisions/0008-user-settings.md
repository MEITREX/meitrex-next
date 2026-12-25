# 0008: Settings of users in one place

**Date:** 14 May 2025  
**Status:** Kept for preferences of users; settings of administrators follow [0023](0023-settings-levels.md)

## Context

Users can set preferences: whether they want gamification, and about what they want to be notified. Several services need to know them.

## Options

- **A:** All settings are stored in the database of the user service.
- **B:** Each service stores the settings that it uses.

## Decision

Option A. It is easier to maintain, and it stays clear where a setting comes from, even if several services use it. Option B would have needed less
communication, but a cache can reduce that as well.

## Consequences

- The preferences are now in the module `user`: gamification, and notifications about gamification and about lectures. Other modules read them through
  its interface, a call within the application. The drawback that led to the thought of a cache is gone.
- Whoever has chosen nothing gets the default set by the administrators, also when it changes later.
- One exception exists: the number of widgets and how often they change is kept by the module `gamification`, because nobody else needs it.
- The settings of administrators and lecturers are a different thing, and are handled the other way round: each module states its own. See
  [0023](0023-settings-levels.md).
