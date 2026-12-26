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

::: warning Automatic points are not tamper-proof
The code of students runs together with the tests, so it can influence the results. Look at the code before a grade counts.
:::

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

### Put them into their own directory

Put hidden tests into the directory that is set under **Edit**, **Directory with hidden tests**. If the exercise has a due
date, builds of students don't get this directory before the results are released. So nobody's code can read these tests
while it is still possible to hand in.

Other hidden tests run with every hand-in, and the code of students can read them. The tab **Tests** warns you beside each
of them.

### When the due date has passed

1. When nobody can submit any more, MEITREX builds every hand-in that counts once more, now with all tests. This can take a
   while. The tab **Students** shows how many are done.
2. Points of hidden tests appear there one by one. Tests that students could already see keep their results.
3. When all are done, students see the results of the hidden tests, and their grades include them. They get a notification.

If a build ends with a system error, the release waits for it. MEITREX tries again after an hour. To do it at once, open the
student and select **Build again**.

Older hand-ins that don't count are not tested with these tests.

## Watch the results

The tab **Students** shows the newest build, the number of hand-ins and the points. Below it are the students who have not
started.

![Students of an exercise with their newest build and points](/guide/programming-students.webp)

Select a student to see all hand-ins with tests and logs, and to get the address of the repository. You can read the code
of students, but you can't push to it.

### Results that may be manipulated

MEITREX marks a result with **Result may be manipulated** if something about it is unusual, and says what. For example, tests
are reported that your solution doesn't have. Only staff see the mark.

The mark is a hint, not a proof: look at the code and talk to the student. A result without a mark can be manipulated, too.

## Give more time

Open the student and select **Extend**. The student can push until the new date. Results of hidden tests are shown to everybody
only after the last extension.

Only administrators of the course can do this. After the results of hidden tests were shown, extensions are no longer
possible.

## If you find a mistake

| You changed | What to do |
|---|---|
| weight or visibility of a test | nothing, the points are correct at once. Students whose points change get a notification |
| the tests or the build settings | select **Build all hand-ins again** under **Setup** |
| the template | tell students who have started what to change |

Hand-ins that are being built while you push new tests get the new tests by themselves.

**System error** is never the fault of the code, and doesn't count as a hand-in. If you see it more than once, tell your
administrator.

## Delete

**Delete** removes the exercise with the repositories and results of all students. You can't undo this.
