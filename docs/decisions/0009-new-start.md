# 0009: A new start without migration of data

**Date:** December 2026  
**Status:** Accepted

## Context

The first platform consisted of fifteen repositories with services, a gateway, a web application and shared libraries. Each service had its own
database, with a history of changes to its tables. The modernisation changes most of this at once: one application, new
tables, another storage for files, and no more GitHub Classroom.

Moving the data of the running system would have needed a program for each service that knows the old and the new form, and the
new tables would have had to respect the old ones.

## Decision

The new platform starts with empty databases. Nothing reads the old ones. All code is in one repository.

The old repositories served as the source of the behaviour: what a function does was taken from them, and the reasons for differences are written down.
The GraphQL interface stayed compatible except for removed features, so the web application could be developed further instead of
written anew.

## Consequences

- Tables could be designed for the new structure. Each module starts with one description of its tables.
- **Courses, progress and points from the first platform are not taken over.** Lecturers upload their material again.
- Installations of the first platform can't be upgraded. A new one is set up beside it.
- From the first release of the new platform on, this no longer holds: changes to tables are applied to existing data when the
  core starts, see [Upgrades](../operations/kubernetes.md#upgrades).
- The origin of the code is documented in the [acknowledgements](../../ACKNOWLEDGEMENTS.md).
