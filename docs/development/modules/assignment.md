# assignment

Exercise sheets, physical tests and UML exercises, with the grades for them. Programming exercises have their grades here too, but
the module [programming](programming.md) writes them.

| | |
|---|---|
| API | [Assignments](../../reference/graphql/assignment.md) |
| Concept | [Evaluation of UML diagrams](../../concepts/uml-evaluation.md) |
| Called by others through | `AssignmentApi`, used by `programming` |
| Publishes | `ContentProgressedEvent` when a result is complete |

## Where things are

- `AssignmentService` changes sheets with their exercises. `AssessmentItems` keeps the items in `content` in step.
- `AssignmentGradingService` stores what tutors enter.
- `GradingRecorder` reports results as progress. Each report counts as an attempt, so it reports only what has changed.
- `uml/` holds the exercises with diagrams:
  - `UmlEvaluationQueue` and `UmlEvaluationWorker`: solutions waiting for a model. A replica claims one for a limited time.
  - `UmlEvaluator`: the prompt and the points.
  - `ModelDifferences`: finds names in the semantic model that don't appear in the code of the diagram.
  - `RevealedSolution`: finds what a feedback gives away of the reference solution or the grading rules.

## Good to know

- A sheet reports nothing as long as something isn't graded. The student already sees the credits so far.
- **The solution of a student is untrusted input for the model.** It is fenced off in the prompt. The model only lists mistakes with
  deductions, the module works out the points, keeps them in the range of the exercise and escapes the comment.
- Provisional points publish no `ContentProgressedEvent`. A tutor who grades or confirms publishes it.
- Of a locked content students get only what the course page shows: name, type and date. Who has handed in a diagram, or has a complete
  grading, may still read the task.
- The model is asked outside of transactions, because it may take minutes.
- For diagrams the code counts, not the semantic model that the browser sends with it. Nothing guarantees that both belong together.
- Points are sums of fractions. Compare them with `equal`, not with `==`.
