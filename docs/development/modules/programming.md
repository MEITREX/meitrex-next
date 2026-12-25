# programming

Programming exercises: git server, builds and automatic grading. All rules and the reasons for them are in the design document
[Programming exercises](../../design/programming-exercises.md). This page only says where to find them in the code.

| | |
|---|---|
| API | [Programming](../../reference/graphql/programming.md) |
| Path of a build | [How things travel](../flows.md#a-build) |
| Settings | [Limits, languages, images](../../reference/settings.md#programming-exercises) |
| Called by others through | `ProgrammingApi`, for feedback of the tutor |
| Publishes | `ContentProgressedEvent`, `StudentCodeSubmittedEvent` |

## Where things are

| Package | Content | Design |
|---|---|---|
| `git` | JGit server, tokens, rights, checks of a push, repositories on disk | [Section 4](../../design/programming-exercises.md#_4-git-server) |
| `exercise` | Exercises, participations, templates for languages, limits, live status | [Sections 2, 3 and 7](../../design/programming-exercises.md#_2-domain-model) |
| `build` | Queue, leases, interface for the build agents | [Section 5](../../design/programming-exercises.md#_5-build-and-grading-flow) |
| `grading` | Credits, release of results, logs | [Section 6](../../design/programming-exercises.md#_6-grading-rules) |

The build agent is the separate project `backend/build-agent`, see [section 8](../../design/programming-exercises.md#_8-build-agent). The images in which code is
built are in `backend/build-agent/images`.

## Good to know

- The name of a repository in an address is looked up in a table. It never becomes a path on the disk.
- What a build reports comes from a machine that has run the code of a student. The list of tests comes from the
  build of the sample solution, never from that of a student.
- Results that students may not see yet must not appear anywhere: not in the API, not in the log, not in the credits in `assignment`.
- `Maintenance` starts lost builds again, releases results on time and cleans up. The core runs with one replica while this
  module is on.

## Add a language

Add a folder to `src/main/resources/programming/templates` and, if no existing image fits, one to `backend/build-agent/images`.
[Section 7](../../design/programming-exercises.md#_7-language-templates) describes both.
