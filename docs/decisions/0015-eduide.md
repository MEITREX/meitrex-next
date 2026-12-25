# 0015: EduIDE as an option of the deployment

**Date:** December 2026  
**Status:** Accepted

## Context

A programming exercise normally needs a git client, an IDE and build tools on the student's own computer. EduIDE starts an
IDE in the browser with a repository already in it.

It is a system of its own: it needs Kubernetes with an Envoy Gateway, resources that hold for the whole cluster, and three host names. Its code has a different licence from that of MEITREX.

## Decision

EduIDE is **an option that the operator switches on**. MEITREX does not install it and only opens a link to it. The link contains the address of the repository with a token
for this student and this exercise. The token is in the part of the address that browsers don't send to a server.

Everything else about programming exercises works without it.

## Consequences

- Operators without Kubernetes, or without the wish for a further system, lose nothing else.
- No code of EduIDE is in MEITREX. Both can be updated on their own.
- Administrators can switch the [browser IDE](../reference/settings.md#programming-ide-enabled) off for the platform or a course, and staff for an exercise.
- The format of the link is not a promise of EduIDE. It is built in one place with a test, so that a change is easy to follow.
- **It has not been tried with a real installation yet.** The link follows the code and documentation of EduIDE 3.2.

See [the guide for EduIDE](../operations/eduide.md) and the
[design document](../design/programming-exercises.md#9-eduide).
