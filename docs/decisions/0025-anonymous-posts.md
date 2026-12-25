# 0025: Anonymous forum posts earn no points

**Date:** December 2026  
**Status:** Accepted

## Context

Some students only dare to ask if nobody sees who is asking. A course can therefore allow
[anonymous posts](../reference/settings.md#media-forum-anonymous-posts). Others then see "Anonymous 1", "Anonymous 2" and so on, the same number for the same person within a thread. Lecturers don't see the real name either.

Posts in the forum also give [experience points](../concepts/experience.md), count for achievements and can complete a daily quest. These are visible to others: the level is
shown next to a name, and leaderboards show who has moved.

## Decision

**Anonymous posts earn nothing**: no points, no achievement and no quest, also not when a reply is accepted as the answer.

Otherwise others could tell who wrote a post by watching whose points rise at that moment.

## Consequences

- Who wants the points posts under their own name. The form says so.
- Asking anonymously is not a disadvantage for learning, only for the game.
- The module for the forum does not publish the event at all. So no other module learns about an anonymous post by accident.
- **Anonymous means towards other people, not towards the database.** The id of the author is stored with the post, because authors have to be able to change and delete it. Whoever has access to the
  database can see it.
- Anonymous posts are off by default. Lecturers decide for their course.
