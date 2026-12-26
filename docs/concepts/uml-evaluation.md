# Evaluation of UML diagrams

Students draw class diagrams with [HyLiMo](https://hylimo.github.io/docs/docs.html), a language in which a diagram is
written as text. A language model evaluates the solution, and tutors have the last word.

```mermaid
flowchart TB
  S[Student submits] --> Q[Queue]
  Q --> M[Model lists mistakes<br/>with deductions]
  M --> P[Server calculates<br/>the points]
  P --> F[Feedback for<br/>the student]
  T[Tutor] -->|grades, always wins| F
```

## What the model gets

- the task, the grading rules and the total points
- the reference solution, if the lecturer has given one, as "one valid solution among several"
- the solution of the student: the code of the diagram and a summary of its classes and relations, which the browser of the student
  derives from the code

It is told to judge the meaning and not the notation: `int` and `Integer` are equal, a different design that meets the same requirement is
right, and the layout does not count.

## From the answer to points

The model returns a list of mistakes, each with a deduction, and a text for the student. **The server calculates the points**:

```text
points = total points − sum of the deductions, between 0 and the total, rounded
```

So the points always fit to the mistakes that were found. An answer that does not have the expected form is refused, and the evaluation
is tried again.

The exercise is passed with the required share of the points. Then it counts as [learned](progress.md#learned).

If the lecturer does not allow showing the solution, the feedback may only give hints. The server checks this. Feedback is replaced by a neutral
sentence if it

- names a class, attribute, method or enumeration entry of the reference solution that is neither in the task nor in the student's diagram,
- names something the grading rules put in quotes or write like `InvoiceItem`, or
- copies six or more words in a row from the reference solution or the grading rules.

Ordinary words such as "add" or "size" count only when they are written as a name, for example `add()` or "the attribute size".

The points stay. Tutors see the original text and the reason. A paraphrase is not noticed. If students may see the solution, only the grading
rules are checked.

An empty diagram gets 0 points without asking the model.

## Provisional points

By default the points count at once, so nobody has to wait in a practice exercise. With the setting
[Automatic points of UML solutions are provisional](../reference/settings.md#assignment-uml-auto-points-provisional), also for a single course,
students see points and feedback at once, marked as provisional. The exercise counts as passed, opens the next stage and gives rewards only
after a tutor has confirmed or corrected the points.

## Protection against tricks

- The solution is marked as untrusted text between two random markers. Text in the diagram that asks for full points is data, not an instruction.
- The summary comes from the browser and can be forged. The model grades the code, and may not give credit for something that is only in the summary.
- The server also compares both by itself: words that are in the summary but not in the code are shown to tutors.
- The feedback is shown as plain text.
- These measures make manipulation harder, not impossible: a model can still be talked into finding no mistakes. Tutors can therefore list
  the solutions that are "Graded by AI, not checked".

## Waiting and failing

Evaluations wait in a queue. If a student submits again while the last solution is still waiting, only the new one is evaluated. An
evaluation that fails is tried three times. After that the student is told. The student can ask for it again, or a tutor grades.

Without AI, or with the setting [Evaluate UML solutions automatically](../reference/settings.md#assignment-uml-auto-evaluation) off, solutions wait for a
tutor.

## Tutors

A tutor can grade every solution, evaluated or not, or confirm an automatic result as it is. Later evaluations don't change that grade. Tutors can also ask for a new evaluation, as
long as nobody has graded the solution.

## Further attempts

Another attempt is possible if the exercise should be [repeated](spaced-repetition.md), and only after its interval in days has passed since the last
attempt. Only the latest solution counts for progress.

## How good is it?

**The present method has not been measured.** For the first version of this feature its developers compared
the points of several models with those of lecturers, for 20 solutions. Those evaluations were stricter than the lecturers with every model, by 1.1 to 2.7 points on
average, and results varied between runs. The method has changed since then (one step instead of two, the code instead of the summary, points calculated
by the server), so these numbers don't apply directly.

Treat the points as a proposal. For anything that counts for a mark, switch on provisional points and let a tutor look at each solution.

## In the code

`UmlEvaluator.kt`, `RevealedSolution.kt`, `UmlEvaluationWorker.kt` and `ModelDifferences.kt` in the module `assignment`. The model is chosen by the task `uml-feedback`, see
[model roles](../design/ai-and-documents.md#_3-3-model-roles).
