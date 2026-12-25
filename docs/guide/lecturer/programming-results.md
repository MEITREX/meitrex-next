# Programming exercises: tests and results

## Tests and points

The tab **Tests** lists the tests that the build of your solution found. To add or rename one, push to the tests repository.

![Tests of an exercise with their weight and when they are shown](/guide/programming-tests.webp)

| Setting | Effect |
|---|---|
| Name for students | Shown instead of the technical name. |
| Weight | The share of the points. 2 counts twice as much as 1, and 0 gives no points. |
| Results are shown | See below. |
| Counts for the skills | The result changes the skill levels of the student. |

Changes work out all points again without new builds.

## Hidden tests

**Results are shown** has three choices:

- **Always**: students see the result after every push.
- **After the due date**: the test counts, but students only learn that it exists. They see the result when nobody can submit
  any more, including those with an extension.
- **Never**: only staff see it. It gives no points.

Hidden tests keep students from working towards the tests only. Say in the task what is tested, and leave enough tests
visible.

An exercise with tests that are shown after the due date is not finished for students until then. So don't make it required
for the next stage.

## Watch the results

The tab **Students** shows the newest build, the number of hand-ins and the points. Below it are the students who have not
started.

![Students of an exercise with their newest build and points](/guide/programming-students.webp)

Select a student to see all hand-ins with tests and logs, and to get the address of the repository. You can read the code
of students, but you can't push to it.

## Give more time

Open the student and select **Extend**. The student can push until the new date. Results of hidden tests are shown to everybody
only after the last extension.

Only administrators of the course can do this. After the results of hidden tests were shown, extensions are no longer
possible.

## If you find a mistake

| You changed | What to do |
|---|---|
| weight or visibility of a test | nothing, the points are correct at once |
| the tests or the build settings | select **Build all hand-ins again** under **Setup** |
| the template | tell students who have started what to change |

**System error** is never the fault of the code, and doesn't count as a hand-in. If you see it more than once, tell your
administrator.

## Delete

**Delete** removes the exercise with the repositories and results of all students. You can't undo this.
