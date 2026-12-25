# 0002: Everything about contents in one place

**Date:** 8 May 2023  
**Status:** Kept, as a module instead of a service

## Context

The plan of the first platform had a course service and a service for the dependencies between contents. The course service had grown to
hold too much logic: besides courses it knew which contents belong where and in which order. The dependency service was very small.

## Decision

Everything about contents moved from the course service to the dependency service: the references to contents, their order, and the
dependencies. Since it no longer handled dependencies only, it was called content service.

## Consequences

- The border has proved itself. Today `course` and `content` are two modules of the [core](0010-modular-core.md) with the same division:
  `course` has courses, chapters and members; `content` has sections, stages, contents, items, skills and the progress of students.
- What is special about one kind of content is still elsewhere: questions in `quiz`, cards in `flashcard`, and so on.
- Because `content` also stores progress, it is the one place that decides whether something is open or learned. The other
  modules ask it or listen to its events.
- A chapter belongs to `course`, but its sections belong to `content`. Deleting a chapter therefore takes an event, see
  [Deleted data](../concepts/deletion.md).
