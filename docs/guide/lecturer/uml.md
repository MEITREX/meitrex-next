# UML exercises

Students draw a class diagram in the browser. An AI can grade it at once, and you or your tutors can correct the result.

## Create the exercise

Select **Create content**, then **UML exercise**, and fill in the [usual fields](contents.md). Then:

- **Points** and **needed to pass**
- **Description**: the task. Name everything that the diagram must contain.
- **Solution**: your diagram. It must be drawn without mistakes before you can save.
  [Draw](../student/uml.md#draw) explains the editor.
- **Grading rules**: what costs how many points. Only you and your tutors see them.
- **Show the solution to students** after they have submitted. Leave it off if the exercise can be repeated and the points
  matter: the next attempt could copy it.

Good grading rules make the automatic result better:

```text
Missing class: 2 points. Missing or wrong multiplicity: 1 point.
Attributes don't need types. An enumeration instead of subclasses is fine.
```

## Attempts

Without repetition, students have one attempt. If you switch on **Students should repeat this content**, they can try again
after the number of days that you enter.

## Automatic grading

After a student submits, the diagram is compared with the task, your solution and your rules. Within minutes the student gets
points and a text with feedback. It is marked as automatic.

If the course has it switched off, or the installation has no AI, a tutor grades. The switch is
**Evaluate UML solutions automatically** in the [settings of the course](course-settings.md).

Automatic points count at once. If they matter for a mark or for admission, switch on **Automatic points of UML solutions are
provisional**: students see their points, but these count only when a tutor has confirmed or corrected them.

## Check and correct

The tab **Solutions** lists all students with their attempts.

![Solutions of an exercise with attempts, points and state](/guide/uml-solutions.webp)

Open a solution to see the diagram, the points and the feedback. The last attempt that was submitted counts.

- Correct points and text and select **Save grading**. The student then sees that a tutor has graded it.
- **Confirm points** accepts an automatic result as it is.
- Choose **Graded by AI, not checked** under **Show** to see what nobody has looked at yet.
- If the feedback of the AI gave away parts of your solution, the student got only the points. You see the text and the reason.
- **Evaluate automatically** starts the grading again, for example after you have changed the rules.
- A warning appears if the data of a diagram doesn't match its text. Look at the diagram yourself then.

Check a few automatic results before you rely on them, above all in the first exercise. See also
[Evaluation of UML diagrams](../../concepts/uml-evaluation.md).
