# 0024: The last administrator of a course can't leave

**Date:** December 2026  
**Status:** Accepted

## Context

Every course has members with one of three roles. Administrators change the course, its contents and its members. Whoever creates a course becomes its first administrator.

Members can leave a course, administrators can remove others and change their roles. In the first platform nothing stopped the last administrator from leaving or from becoming a student. After that nobody in the course could
change it or give the role to somebody else. Only an administrator of the whole platform could still help.

## Decision

A course always has at least one administrator. **The core refuses to delete the membership of the last one or to give them another role**, with the code `LAST_ADMINISTRATOR`. This holds for everybody, administrators of the
platform included.

## Consequences

- Whoever wants to leave makes somebody else an administrator first.
- If two administrators leave at the same moment, only one succeeds. The core locks the memberships while it checks.
- A course that nobody wants to keep has to be deleted, which removes all memberships.
- The rule only looks at memberships. If the last administrator is deleted from the platform, the course has none any more. An
  administrator of the platform has to add another one then. Only people who delete themselves are stopped before that. See [Deleted data](../concepts/deletion.md#a-user).

What each role may do is listed under [Permissions](../development/permissions.md).
