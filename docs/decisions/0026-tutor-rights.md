# 0026: Tutors grade submissions and see members

**Date:** December 2026  
**Status:** Accepted

## Context

A course knows three roles: student, tutor and administrator. In the first platform the role of the tutor had hardly any effect. Its documentation said that it "currently has no purpose" and was meant for correcting
homework later. Grading was reserved to administrators in most places. Whoever was to help with it had to become an administrator, and could then also change contents and members or delete the course.

## Decision

Tutors get what they need for grading, and nothing that changes the course:

- They see all submissions, enter points, and correct the evaluation of UML diagrams.
- They see the results and repositories of programming exercises.
- They see the members of the course with their real names.
- They see chapters and contents that are not open to students yet.

Only administrators change contents, settings and memberships.

## Consequences

- Grading no longer needs a role with full rights.
- Tutors see personal data: names, results and progress of the students in their course. They don't see them for other courses.
- A tutor can grade everything in the course. There is no division into groups.
- Tutors don't see chats with the tutor of the platform. Those belong to the student.
- The grade of a person always wins over an automatic one, see [Evaluation of UML diagrams](../concepts/uml-evaluation.md#tutors).

All rights are listed under [Permissions](../development/permissions.md).
