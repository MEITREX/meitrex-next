# 0016: No connection to the Tutor Management System

**Date:** December 2026  
**Status:** Accepted

## Context

Exercise sheets and written tests are often graded on paper or in files, not in MEITREX. The first platform imported their results from the Tutor Management System (TMS), an
external system. For that it had to know which student there is which user here, and which exercise belongs to which. In MEITREX itself the results could be neither edited
nor entered.

The TMS is hardly in use any more.

## Decision

The connection is removed, with everything that existed only for it: the import, the assignment of students to external ids, and the ids themselves.

Instead, **tutors enter the results in MEITREX**. An exercise sheet or a test has a table with a row for each student and a column for each exercise or part of one.

## Consequences

- One system fewer has to be reachable, and nobody has to match names.
- Tutors type in the results. A table saves all of its values at once.
- "Not graded yet" and "0 points" are different things. A result counts as [progress](../concepts/progress.md) only when all of its parts are graded.
- Tutors need the right to grade. See [0026](0026-tutor-rights.md).
- There is no import from a file. An interface for it exists in GraphQL: `saveGradings` takes the results of up to 200 students per call.
