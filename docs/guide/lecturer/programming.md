# Programming exercises

Students get a repository with starting code and push their work. Every push is built and tested automatically.

You need some knowledge of Git and of a test framework. If **Programming exercise** is missing in the menu, your installation
or your course doesn't use it.

## Create the exercise

Select **Create content**, then **Programming exercise**.

| Field | Good to know |
|---|---|
| Language | Can't be changed later. It decides about the example and the tools. |
| Short name | Part of the address of the repositories. Can't be changed later. |
| Points, needed to pass | The tests share the points. |
| Release date | Students can't start before. Empty: at once. |
| Due date | After this moment pushes are refused. Without one, no result can be shown later. |
| What counts | The latest hand-in or the best one. |
| Number of hand-ins | No limit, a fixed number, or a deduction for each further one. |
| Ways to work on it | Clone to one's own computer, or the browser IDE if the installation has one. |
| Task | Written in Markdown, with a preview. |

## The three repositories

After **Create exercise** you have a small example that works. It consists of three repositories:

| Repository | Contains | Who sees it |
|---|---|---|
| Template | the code that students start with | students, as their own copy |
| Solution | your sample solution | only staff |
| Tests | the tests and the build files | only staff |

Under **Setup**, select **Clone** at a repository to get the command and an access token. Change the example, commit, and
push to `main`. MEITREX builds the template and the solution after every push.

::: warning Change the template before you release
A later change of the template only reaches students who have not started yet.
:::

## Check the setup

The list under **Setup** tells you whether the exercise is ready.

![Checklist of an exercise that is ready, with its repositories below](/guide/programming-setup.webp)

**Students can't start until your solution has passed all tests once.** Two more points are recommended: the task is
described, and the template builds, so that students don't start with an error.

If the template already passes all tests, MEITREX warns you: students would get all points for nothing.

## Build settings

**Edit** also lets you change the build:

- the **image** with the tools. It must contain all libraries, because builds normally have no internet access.
- the **paths** that are taken from the student, for example `src`. Everything else comes from your tests repository, so a hand-in can't replace the tests.
- the **directory with hidden tests** in the tests repository, for example `tests/hidden`. See [Hidden tests](programming-results.md#hidden-tests).
- the **phases** with their scripts, and where the results of the tests are (JUnit XML)
- the **limits** for time, memory and processors

For a phase you decide whether students can read its log. If not, write a hint that they see when it fails. The log of the
phase that compiles the tests can reveal the tests.

## Next

[Tests, points and results](programming-results.md).
