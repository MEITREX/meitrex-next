# Domain model

This page names the things MEITREX stores and how they belong together. The other pages use these terms.

## Courses and contents

```mermaid
flowchart TD
  U[User] -->|member as student, tutor or administrator| C[Course]
  C --> CH[Chapter]
  CH --> SE[Section]
  SE --> ST[Stage]
  CH --> CO[Content]
  ST -.->|required or optional| CO
  CO --> M[Media content]
  CO --> A[Assessment]
  A --> I[Item]
  I -->|trains| SK[Skill]
  M -.->|links to| MR[Media record]
```

| Term | Meaning |
|---|---|
| Course | Has a start, an end and a published state. Outside of that students can't open it |
| Membership | A user has one role in a course: student, tutor or administrator |
| Chapter | Numbered part of a course with a start and an end date |
| Section | Named part of a chapter |
| Stage | Step within a section. Groups contents into required and optional ones |
| Content | Something to work on. Belongs to one chapter and to one stage at most |
| Media content | A content made of one or more media records |
| Media record | An uploaded file. It belongs to the person who uploaded it and can be used in several courses. Students can open it while a content that shows it is open |
| Assessment | A content with a result |
| Item | The smallest part with a result of its own: a question, a flashcard, an exercise of a sheet |
| Skill | Something to learn in a course, with a name and a category |

Every content has a name, a suggested date, reward points and tags. The points count for
[growth](reward-scores.md#growth). An assessment also has skill points, skill types, and optionally an interval after which
it should be [repeated](spaced-repetition.md).

## Kinds of assessments

| Kind | Items | Result comes from |
|---|---|---|
| Quiz | Questions | The server compares the answers with the solution |
| Flashcards | Cards | The student says whether they knew the card |
| Exercise sheet or test (in the code: assignment) | Exercises and their parts | Points given by tutors |
| Programming exercise | Items chosen for its test cases | Tests that run after each push |
| UML exercise | One for the whole exercise | A model or a tutor, see [Evaluation of UML diagrams](uml-evaluation.md) |
| Submission | Tasks | Points given by tutors for files that were handed in |

In the code a programming exercise is an assignment too, whose grading is automatic.

## Skills

A skill belongs to one course. Lecturers pick skills from a list of knowledge areas or write their own. Two skills with
the same name and category, regardless of upper and lower case, are one skill. A skill that no item uses any more is
deleted.

Each item states which skills it trains and on which levels of Bloom's taxonomy. See [Skills](skills.md).

## Data that belongs to a user

| Scope | Data |
|---|---|
| Content | Attempts, learned or not, next repetition, answers, submissions and their results |
| Course | Reward scores, skill levels, achievements, quests, login streak, leaderboard points, forum posts |
| Whole platform | Experience points, coins, items, player type, preferences, nickname, chats with the tutor |

Names and passwords are not in MEITREX's own database. They are in Keycloak, which handles the sign-in.

## In the code

Each area is a module with its own database schema: `course` has courses, chapters and memberships, `content` has
sections, stages, contents, items, skills and progress. Modules such as `quiz` hold what is special about one kind of
content. They refer to a content by its id and have no foreign keys into other schemas. The
[backend guide](../development/backend.md) explains the rules between modules.
