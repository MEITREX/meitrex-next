# quiz

Questions and their correction. Name, chapter and progress of a quiz are in [content](content.md).

| | |
|---|---|
| API | [Quizzes](../../reference/graphql/quiz.md) |
| Settings | [Correction, solutions](../../reference/settings.md#quizzes) |
| Called by others through | `QuizApi`, for hints of the tutor |
| Publishes | `ContentProgressedEvent` when a quiz is finished |

## Where things are

- `QuestionBody` holds everything that depends on the type of a question. It is stored as JSON in one column, so a new type needs no
  new table.
- `QuizService` decides what a student may see. `QuizCompletionService` corrects and reports the result.
- `QuestionSelections` remembers which questions a student got from a quiz with random questions, so that exactly these are graded.
- `QuizChangeController` holds the nested mutations of `mutateQuiz`. `QuizChange` is their parent and exists only if the user may
  change the quiz.

## Good to know

- **Students don't get solutions.** Fields that give an answer away hold placeholders, and `Quiz.solutionsHidden` says so.
  The core corrects the answers. If you add a type of question, add the placeholder and the correction, and test that
  a student can't read the solution.
- From the pool of a random quiz students could pick the easiest questions. They therefore only see the questions they got.
- Older clients could judge the answers in the browser. This way is off by default, because results can be faked.
- A student can submit a quiz 100 times a day, and only the newest 20 answers to each question are kept. So a script cannot fill the tables of
  the modules that listen.
- Tutors and administrators can try out a quiz at any time, also when it is locked.

## Add a type of question

1. Add the types and inputs to the schema.
2. Add a variant to `QuestionBody`. It says when a question is valid, when an answer is right, and which text the search may
   show.
3. Map it for lecturers and, without its solution, for students.
4. Add editor and player in `frontend/components/quiz`.
