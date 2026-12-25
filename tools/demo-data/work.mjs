// What students do, and what tutors and lecturers answer. Whatever a student has already done is not repeated.
import { byName, contentsOf, eventually, User } from "./api.mjs";
import { uploadSubmissionFile } from "./contents.mjs";
import { pdf } from "./pdf.mjs";
import { pushSolutions } from "./programming.mjs";
import { QUESTION_TYPES } from "./questions.mjs";

const contentsIn = (course) => course.chapters.flatMap(({ sections, more = [] }) => [...sections.flatMap(({ stages }) => stages.flat()), ...more]);

export async function study(courseId, course) {
  for (const [name, finished] of Object.entries(course.progress ?? {})) {
    const student = await User.named(name);
    if (course.settings?.["gamification.enabled"] !== false) {
      await student.run("mutation($id: UUID!) { loginUser(courseId: $id) }", { id: courseId });
      // the first look at a course draws the quests of the day
      await student.run("query($id: UUID!) { coursesByIds(ids: [$id]) { dailyQuests { id } } }", { id: courseId });
    }
    for (const contentName of finished) await workOn(student, courseId, byName(contentsIn(course), contentName));
  }
  const teacher = await User.named(course.tutors[0] ?? "lecturer");
  for (const definition of contentsIn(course)) {
    const participate = { SHEET: gradeSheet, SUBMISSION: handIn, UML_EXERCISE: draw, PROGRAMMING: pushSolutions }[definition.type];
    const id = participate && byName(await contentsOf(teacher, courseId), definition.name)?.id;
    if (id) await participate(id, definition, teacher, courseId);
  }
}

async function workOn(student, courseId, definition) {
  // the server opens the next stage in the background
  const content = await eventually(20, async () => {
    const found = byName(await contentsOf(student, courseId), definition.name);
    return found.isAvailableToBeWorkedOn && found;
  });
  if (!content) throw new Error(`${student.name} cannot work on "${definition.name}": it is locked. Is it in a later stage than its predecessors in "progress"?`);
  if (content.userProgressData.lastLearnDate) return;
  if (definition.type === "MEDIA") await readMedia(student, content.id);
  if (definition.type === "QUIZ") await solveQuiz(student, content.id, definition);
  if (definition.type === "FLASHCARDS") await learnFlashcards(student, content.id, definition);
}

async function readMedia(student, contentId) {
  const { mediaRecordsByContentIds: records } = await student.run("query($id: UUID!) { mediaRecordsByContentIds(contentIds: [$id]) { id } }", { id: contentId });
  for (const { id } of records[0]) await student.run("mutation($id: UUID!) { logMediaRecordWorkedOn(mediaRecordId: $id) { id } }", { id });
}

async function solveQuiz(student, quizId, { questions }) {
  const { findQuizzesByAssessmentIds: quizzes } = await student.run(
    `query($id: UUID!) { findQuizzesByAssessmentIds(assessmentIds: [$id]) {
       selectedQuestions { itemId number ... on MultipleChoiceQuestion { answers { answerId answerText } } }
     } }`,
    { id: quizId },
  );
  const answers = quizzes[0].selectedQuestions.map((question) => {
    const definition = questions[question.number - 1];
    return { questionId: question.itemId, ...QUESTION_TYPES[definition.kind].answer(definition, question) };
  });
  await student.run("mutation($input: SubmitQuizAnswersInput!) { submitQuizAnswers(input: $input) { feedback { success } } }", { input: { quizId, answers } });
}

/** All cards, or the first ones in [known]: some known, some not. */
async function learnFlashcards(student, id, { known }) {
  const { findFlashcardSetsByAssessmentIds: sets } = await student.run(
    "query($id: UUID!) { findFlashcardSetsByAssessmentIds(assessmentIds: [$id]) { flashcards { itemId userProgressData { lastLearned } } } }",
    { id },
  );
  const cards = sets[0].flashcards;
  if (cards.some(({ userProgressData }) => userProgressData.lastLearned)) return;
  for (const [index, successful] of (known ?? cards.map(() => true)).entries()) {
    await student.run("mutation($input: LogFlashcardLearnedInput!) { logFlashcardLearned(input: $input) { success } }", {
      input: { flashcardId: cards[index].itemId, successful },
    });
  }
}

/** [grades] holds one list per student with the credits in the order of the sheet; missing ones are not graded yet. */
async function gradeSheet(id, { grades }, teacher) {
  const { findAssignmentsByAssessmentIds: assignments, getGradingsForAssignment: gradings } = await teacher.run(
    `query($id: UUID!) {
       findAssignmentsByAssessmentIds(assessmentIds: [$id]) { exercises { itemId subexercises { itemId } } }
       getGradingsForAssignment(assessmentId: $id) { studentId }
     }`,
    { id },
  );
  const items = assignments[0].exercises.flatMap(({ itemId, subexercises }) => (subexercises.length ? subexercises.map((part) => part.itemId) : [itemId]));
  const inputs = [];
  for (const [name, credits] of Object.entries(grades)) {
    const studentId = (await User.named(name)).id;
    if (gradings.some((grading) => grading.studentId === studentId)) continue;
    inputs.push(
      items.length
        ? { studentId, items: credits.map((achievedCredits, index) => ({ itemId: items[index], achievedCredits })) }
        : { studentId, achievedCredits: credits[0] },
    );
  }
  if (inputs.length) await teacher.run("mutation($id: UUID!, $gradings: [GradingInput!]!) { saveGradings(assessmentId: $id, gradings: $gradings) { studentId } }", { id, gradings: inputs });
}

async function handIn(assessmentId, { solutions, tasks }, _teacher, courseId) {
  const lecturer = await User.named("lecturer");
  for (const [name, { pages, scores }] of Object.entries(solutions)) {
    const student = await User.named(name);
    const { submissionExerciseByUser: own } = await student.run("query($id: UUID!) { submissionExerciseByUser(assessmentId: $id) { tasks { itemId number } solutions { id files { uploaded } result { status } } } }", { id: assessmentId });
    let solution = own.solutions[0];
    if (!solution) {
      const { uploadSolution } = await student.run("mutation($solution: InputSubmissionSolution!) { uploadSolution(solution: $solution) { id files { uploaded } result { status } } }", {
        solution: { courseId, submissionExerciseId: assessmentId },
      });
      solution = uploadSolution;
    }
    if (!solution.files.some(({ uploaded }) => uploaded)) {
      await uploadSubmissionFile(
        student,
        "mutation($id: UUID!, $solution: UUID!, $name: String!, $size: Float!) { file: createSolutionFile(name: $name, solutionId: $solution, assessmentId: $id, fileSize: $size) { id uploadUrl } }",
        { id: assessmentId, solution: solution.id, name: "Solution.pdf" },
        pdf(pages),
      );
    }
    if (!scores || solution.result.status !== "pending") continue;
    const passed = 2 * scores.reduce((sum, score) => sum + score) >= tasks.reduce((sum, [, maxScore]) => sum + maxScore, 0);
    const itemIds = own.tasks.toSorted((a, b) => a.number - b.number).map(({ itemId }) => itemId);
    await lecturer.run("mutation($result: InputResult!) { updateResult(result: $result) { status } }", {
      result: { id: solution.id, assessmentId, courseId, status: passed ? "passed" : "failed", results: scores.map((score, index) => ({ itemId: itemIds[index], score })) },
    });
  }
}

/** Attempts with points are graded; one that is not submitted stays a draft. */
async function draw(assessmentId, { attempts }, teacher) {
  for (const [name, drawings] of Object.entries(attempts)) {
    const student = await User.named(name);
    const { getUmlExerciseByAssessmentId: exercise } = await student.run(
      "query($id: UUID!, $student: UUID!) { getUmlExerciseByAssessmentId(assessmentId: $id) { solutionsByStudent(studentId: $student) { id submittedAt feedback { gradedByTutor } } } }",
      { id: assessmentId, student: student.id },
    );
    for (const [index, { diagram, submitted, points, comment }] of drawings.entries()) {
      let solution = exercise.solutionsByStudent[index];
      if (!solution || (submitted && !solution.submittedAt)) {
        const { mutateUmlExercise } = await student.run(
          `mutation($id: UUID!, $student: UUID!, $diagram: UmlDiagramInput!, $submit: Boolean!) {
             mutateUmlExercise(assessmentId: $id) { saveStudentSolution(studentId: $student, diagram: $diagram, submit: $submit) { id feedback { gradedByTutor } } }
           }`,
          { id: assessmentId, student: student.id, diagram: { diagramCode: diagram }, submit: submitted },
        );
        solution = mutateUmlExercise.saveStudentSolution;
      }
      if (points === undefined || solution.feedback?.gradedByTutor) continue;
      await teacher.run(
        `mutation($id: UUID!, $solution: UUID!, $points: Int!, $comment: String!) {
           mutateUmlExercise(assessmentId: $id) { gradeSolution(solutionId: $solution, points: $points, comment: $comment) { id } }
         }`,
        { id: assessmentId, solution: solution.id, points, comment },
      );
    }
  }
}

export async function seedForum(courseId, threads) {
  const lecturer = await User.named("lecturer");
  const { forumByCourseId: forum } = await lecturer.run("query($id: UUID!) { forumByCourseId(id: $id) { id threads { id title numberOfPosts } } }", { id: courseId });
  const contents = await contentsOf(lecturer, courseId);
  for (const definition of threads) {
    const author = await User.named(definition.by);
    const contentId = definition.about && byName(contents, definition.about).id;
    const thread = byName(forum.threads, definition.title) ?? { ...(await createThread(author, forum.id, contentId, definition)), numberOfPosts: 0 };
    for (const answer of definition.answers.slice(thread.numberOfPosts)) {
      const helper = await User.named(answer.by);
      const { addPost } = await helper.run("mutation($post: InputPost!) { addPost(post: $post) { id } }", { post: { threadId: thread.id, content: answer.text } });
      if (answer.accepted) await author.run("mutation($id: UUID!) { selectAnswer(postId: $id) { id } }", { id: addPost.id });
    }
  }
}

async function createThread(author, forumId, contentId, { title, info, text }) {
  const thread = { forumId, title, threadContentReference: contentId && { contentId }, [info ? "info" : "question"]: { content: text } };
  const kind = info ? "InfoThread" : "QuestionThread";
  return (await author.run(`mutation($thread: Input${kind}!) { created: create${kind}(thread: $thread) { id } }`, { thread })).created;
}

/** The first student answers the survey about player types and buys something; the second one still sees the survey. */
export async function play({ name, survey, item }) {
  const player = await User.named(name);
  const { PlayerHexadScoreExists: answered } = await player.run("query($id: UUID!) { PlayerHexadScoreExists(userId: $id) }", { id: player.id });
  if (!answered) {
    await player.run("mutation($id: UUID!, $input: PlayerAnswerInput!) { evaluatePlayerHexadScore(userId: $id, input: $input) { defaultInput } }", {
      id: player.id,
      input: { noNotification: true, answers: Object.entries(survey).map(([statement, agreement]) => ({ statement, agreement })) },
    });
  }

  const inventory = async () => (await player.run("{ inventoryForUser { unspentPoints items { itemId unlocked } } }")).inventoryForUser;
  if ((await inventory()).items.some(({ itemId, unlocked }) => itemId === item.id && unlocked)) return;
  // quests and achievements are paid in the background
  const rich = await eventually(20, async () => (await inventory()).unspentPoints >= item.price);
  if (!rich) return console.warn(`${name} has not earned enough coins to buy "${item.name}".`);
  await player.run("mutation($id: UUID!) { buyItem(itemId: $id) { unspentPoints } }", { id: item.id });
  await player.run("mutation($id: UUID!) { equipItem(itemId: $id) { unspentPoints } }", { id: item.id });
}
