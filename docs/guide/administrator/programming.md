# Programming exercises

Programming exercises run code that students wrote. That needs more than the rest of the platform.

## What they need

- **The git server.** It is part of MEITREX.
- **A build agent.** It builds and tests hand-ins in isolated containers. Without one, students can push, but their
  hand-ins wait.
- **Images** with the tools for each language.
- **[EduIDE](../../operations/eduide.md)**, optional: an editor in the browser, for people who can't install anything.

The [operations manual](../../operations/kubernetes.md#programming-exercises) describes the installation and what protects it. To try it
on one computer, see [Running it on one machine](../../operations/compose.md#optional-parts).

## Settings

Under **Administration**, **Programming exercises**:

| Setting | Good to know |
|---|---|
| Programming exercises | Off: existing exercises are kept, but nobody can use them. |
| Browser IDE | Only has an effect if EduIDE is installed. |
| Languages | Empty offers all. Otherwise a list, such as `java-gradle, python-pytest`. |
| Builds may use the internet | The deployment must allow it as well, and then each exercise. Off is safer. |
| Longest build, memory, CPU | The most that a lecturer can choose for an exercise. |
| Keep build logs | For a number of days, and for the newest 20 hand-ins of a student and the best one. Older logs are deleted. Results stay. |
| Pushes per minute, per day | 10 and 300 for each student and exercise. A push above that is refused. This stops scripts, not people. |
| Space for the repositories of a student | 1024 MiB for all exercises together. Compare it with the size of the volume. |
| Space for a repository of lecturers | 1024 MiB for each template, solution and test repository. |
| Largest file in a repository | 10 MiB. A push with a larger file is refused. |

These languages are there from the start:

| Id | Language |
|---|---|
| `java-gradle` | Java 25 with Gradle |
| `java-maven` | Java 25 with Maven |
| `python-pytest` | Python 3 with pytest |
| `generic` | any other: the lecturer names an image and writes the scripts |

## Before a large course

Many students push in the last hour. Work out how long the queue gets: with 200 hand-ins of one minute each and four
builds at once, the last student waits 50 minutes. More places for builds are a matter of the
[installation](../../operations/kubernetes.md#limits).

## When something doesn't work

| Students see | Look at |
|---|---|
| Waiting, for a long time | Is a build agent running? Are there enough places? |
| System error | The log of the build agent. Often an image can't be loaded. |
| "Your repositories take up too much space" | Each student has 1 GB, if you haven't set another number. Often build results were committed. |
| "You have reached the limit of … hand-ins for this exercise today" | The limit for pushes. Raise it if honest work needs more. |
