# 0014: Own git server and automatic grading

**Date:** December 2026  
**Status:** Accepted

## Context

Code exercises used to be created in GitHub Classroom, graded by GitHub Actions and fetched into MEITREX from there. Lecturers worked on two platforms, students
had to connect a GitHub account, and the code of students was with an outside service. The project no longer wants to rely on GitHub Classroom,
and prefers built-in solutions to such services.

Artemis, the learning platform of the Technical University of Munich, shows that a learning platform can bring its own git server and grading.

## Decision

MEITREX has **its own git server and grades by itself**, following the model of Artemis.

- Each student gets a repository for each exercise. The core serves git over HTTPS and checks who may do what.
- After a push the core creates a build. Separate build agents run the tests in a container without network. The result appears on the page of the exercise.
- The agent gets the files as a zip archive. Unlike in Artemis it needs no access to git, so it has no credentials worth stealing.
- Access tokens are calculated, not stored. A copy of the database gives nobody access.

The connection to GitHub Classroom and the linking of GitHub accounts are removed.

## Consequences

- Students need only their MEITREX account and git, or [an IDE in the browser](0015-eduide.md).
- Operators have more to run: the agents, and a volume with the repositories that has to be backed up together with the database.
- There can be only [one instance of the core](0010-modular-core.md).
- The container protects the platform, not the tests. Code of students can read the tests while they run, or forge results.
- Not included: SSH, teams, exams, a check for plagiarism.

The details are in the [design document](../design/programming-exercises.md).
