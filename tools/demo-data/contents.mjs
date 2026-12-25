// What the lecturer creates. An interrupted run may have left a content with only some of its parts, so those are added.
import { randomUUID } from "node:crypto";
import { readFile } from "node:fs/promises";
import { daysFromNow, dueInDays, rich } from "./api.mjs";
import { pdf } from "./pdf.mjs";
import { QUESTION_TYPES } from "./questions.mjs";

/** The id of the content, which is created unless [existing] is its id. */
export function seedContent(lecturer, course, chapter, definition, existing) {
  const { create, complete } = CONTENT_TYPES[definition.type];
  const metadata = {
    name: definition.name,
    type: CONTENT_TYPES[definition.type].contentType ?? definition.type,
    suggestedDate: daysFromNow(chapter.startsInDays + 10),
    rewardPoints: 10,
    chapterId: chapter.id,
    tagNames: ["demo"],
  };
  const assessment = { metadata, assessmentMetadata: { skillPoints: 10, skillTypes: [definition.skillType ?? "UNDERSTAND"], initialLearningInterval: 7 } };
  return (async () => {
    const id = existing ?? (await create(lecturer, { course, metadata, assessment, definition }));
    await complete?.(lecturer, id, definition);
    return id;
  })();
}

const item = (skill, bloomLevel) => ({
  associatedSkills: [{ skillName: skill, skillCategory: "Software Engineering", isCustomSkill: true }],
  associatedBloomLevels: [bloomLevel],
});

const CONTENT_TYPES = {
  MEDIA: {
    async create(lecturer, { metadata, definition }) {
      const records = [await uploadRecord(lecturer, `${metadata.name}.pdf`, "DOCUMENT", pdf(definition.pages), "application/pdf")];
      if (definition.video) {
        const video = await readFile(new URL(`files/${definition.video}`, import.meta.url));
        records.push(await uploadRecord(lecturer, definition.video, "VIDEO", video, "video/mp4"));
      }
      const created = await lecturer.run(
        "mutation($content: CreateMediaContentInput!, $records: [UUID!]!) { createMediaContentAndLinkRecords(contentInput: $content, mediaRecordIds: $records) { id } }",
        { content: { metadata }, records },
      );
      return created.createMediaContentAndLinkRecords.id;
    },
  },

  QUIZ: {
    async create(lecturer, { assessment, definition: { questions, drawn } }) {
      const quiz = {
        requiredCorrectAnswers: Math.ceil((drawn ?? questions.length) / 2),
        questionPoolingMode: drawn ? "RANDOM" : "ORDERED",
        numberOfRandomlySelectedQuestions: drawn,
      };
      const created = await lecturer.run(
        "mutation($assessment: CreateAssessmentInput!, $quiz: CreateQuizInput!) { createQuizAssessment(assessmentInput: $assessment, quizInput: $quiz) { id } }",
        { assessment, quiz },
      );
      return created.createQuizAssessment.id;
    },
    async complete(lecturer, id, { skill, questions }) {
      const { findQuizzesByAssessmentIds: quizzes } = await lecturer.run("query($id: UUID!) { findQuizzesByAssessmentIds(assessmentIds: [$id]) { questionPool { itemId } } }", { id });
      for (const question of questions.slice(quizzes[0].questionPool.length)) {
        const { type, input } = QUESTION_TYPES[question.kind].create(question);
        await lecturer.run(
          `mutation($id: UUID!, $item: CreateItemInput!, $question: Create${type}QuestionInputWithoutItem!) {
             mutateQuiz(assessmentId: $id) { add${type}Question(assessmentId: $id, item: $item, questionInput: $question) { assessmentId } }
           }`,
          { id, item: item(skill, "UNDERSTAND"), question: { ...input, hint: question.hint && rich(question.hint) } },
        );
      }
    },
  },

  FLASHCARDS: {
    async create(lecturer, { assessment }) {
      const created = await lecturer.run(
        "mutation($assessment: CreateAssessmentInput!) { createFlashcardSetAssessment(assessmentInput: $assessment, flashcardSetInput: { flashcards: [] }) { id } }",
        { assessment },
      );
      return created.createFlashcardSetAssessment.id;
    },
    async complete(lecturer, id, { skill, cards }) {
      const { findFlashcardSetsByAssessmentIds: sets } = await lecturer.run("query($id: UUID!) { findFlashcardSetsByAssessmentIds(assessmentIds: [$id]) { flashcards { itemId } } }", { id });
      for (const [front, back] of cards.slice(sets[0].flashcards.length)) {
        const sides = [
          { label: "Term", text: rich(front), isQuestion: true, isAnswer: false },
          { label: "Meaning", text: rich(back), isQuestion: false, isAnswer: true },
        ];
        await lecturer.run(
          `mutation($id: UUID!, $item: CreateItemInput!, $card: CreateFlashcardInputWithoutItem!) {
             mutateFlashcardSet(assessmentId: $id) { createFlashcard(assessmentId: $id, item: $item, flashcardInput: $card) { flashcard { itemId } } }
           }`,
          { id, item: item(skill, "REMEMBER"), card: { sides } },
        );
      }
    },
  },

  SHEET: {
    contentType: "ASSIGNMENT",
    async create(lecturer, { assessment, definition: { kind, description, skill, exercises, totalCredits } }) {
      const created = await lecturer.run(
        "mutation($assessment: CreateAssessmentInput!, $assignment: CreateAssignmentInput!) { createAssignmentAssessment(assessmentInput: $assessment, assignmentInput: $assignment) { id } }",
        {
          // items are taken in this order: exercise, its parts, next exercise
          assessment: { ...assessment, items: exercises.flatMap(({ parts }) => [0, ...parts].map(() => item(skill, "APPLY"))) },
          assignment: {
            assignmentType: kind,
            description,
            totalCredits,
            date: dueInDays(-1),
            exercises: exercises.map(({ credits, parts }, index) => ({
              itemId: randomUUID(),
              number: `${index + 1}`,
              totalExerciseCredits: credits,
              subexercises: parts.map((part, position) => ({
                itemId: randomUUID(),
                parentExerciseId: randomUUID(),
                number: `${index + 1}${"abcdef"[position]}`,
                totalSubexerciseCredits: part,
              })),
            })),
          },
        },
      );
      return created.createAssignmentAssessment.id;
    },
  },

  SUBMISSION: {
    async create(lecturer, { assessment, definition: { daysLeft } }) {
      const created = await lecturer.run(
        "mutation($assessment: CreateAssessmentInput!, $end: DateTime!) { createSubmissionAssessment(assessmentInput: $assessment, submissionExerciseInput: { endDate: $end }) { id } }",
        { assessment, end: dueInDays(daysLeft) },
      );
      return created.createSubmissionAssessment.id;
    },
    async complete(lecturer, id, { skill, tasks, sheet }) {
      const { submissionExerciseForLecturer: exercise } = await lecturer.run("query($id: UUID!) { submissionExerciseForLecturer(assessmentId: $id) { tasks { itemId } files { uploaded } } }", { id });
      for (const [index, [name, maxScore]] of tasks.entries()) {
        if (index < exercise.tasks.length) continue;
        await lecturer.run(
          `mutation($id: UUID!, $task: InputTaskWithoutItem!, $item: CreateItemInput!) {
             mutateSubmission(assessmentId: $id) { addTask(assessmentId: $id, submissionInput: $task, item: $item) { assessmentId } }
           }`,
          { id, task: { number: index + 1, name, maxScore }, item: item(skill, "CREATE") },
        );
      }
      if (exercise.files.some(({ uploaded }) => uploaded)) return;
      await uploadSubmissionFile(lecturer, "mutation($id: UUID!, $name: String!, $size: Float!) { file: createExerciseFile(name: $name, assessmentId: $id, fileSize: $size) { id uploadUrl } }", { id, name: "Task.pdf" }, pdf(sheet));
    },
  },

  UML_EXERCISE: {
    async create(lecturer, { course, assessment, definition: { description, solution, totalPoints } }) {
      // without a waiting time, so that a student can have several attempts at once
      const repeatable = { ...assessment, assessmentMetadata: { ...assessment.assessmentMetadata, initialLearningInterval: 0 } };
      const created = await lecturer.run(
        "mutation($assessment: CreateAssessmentInput!, $exercise: CreateUmlExerciseInput!) { createUMLAssessment(assessmentInput: $assessment, createUmlExerciseInput: $exercise) { id } }",
        { assessment: repeatable, exercise: { description, showSolution: true, totalPoints, courseId: course, tutorSolution: { diagramCode: solution } } },
      );
      return created.createUMLAssessment.id;
    },
  },

  PROGRAMMING: {
    contentType: "ASSIGNMENT",
    async create(lecturer, { assessment, definition: { shortName, language, problem, credits } }) {
      const created = await lecturer.run(
        "mutation($assessment: CreateAssessmentInput!, $input: CreateProgrammingExerciseInput!) { createProgrammingAssessment(assessmentInput: $assessment, input: $input) { id } }",
        { assessment, input: { shortName, languageTemplate: language, totalCredits: credits, problemStatement: problem, dueDate: dueInDays(30) } },
      );
      return created.createProgrammingAssessment.id;
    },
  },
};

/** Records belong to the lecturer and survive their course, so one that is there under this name is used again. */
async function uploadRecord(lecturer, name, type, content, contentType) {
  const { userMediaRecords } = await lecturer.run("{ userMediaRecords { id name fileSize } }");
  const existing = userMediaRecords.find((record) => record.name === name && record.fileSize === content.length);
  if (existing) return existing.id;
  const { createMediaRecord: record } = await lecturer.run("mutation($input: CreateMediaRecordInput!) { createMediaRecord(input: $input) { id } }", {
    input: { name, type, contentIds: [] },
  });
  const { url } = await lecturer.run("mutation($id: UUID!, $size: Float!) { url: createMediaRecordUpload(id: $id, fileSize: $size) }", {
    id: record.id,
    size: content.length,
  });
  await lecturer.upload(url, content, contentType);
  await lecturer.run("mutation($id: UUID!) { confirmMediaRecordUpload(id: $id) { id } }", { id: record.id });
  return record.id;
}

/** For the files of submission exercises, both of lecturers and of students. The mutation gets the $size of the file. */
export async function uploadSubmissionFile(user, mutation, variables, content) {
  const { file } = await user.run(mutation, { ...variables, size: content.length });
  await user.upload(file.uploadUrl, content, "application/pdf");
  await user.run("mutation($id: UUID!) { confirmSubmissionFileUpload(fileId: $id) { uploaded } }", { id: file.id });
}
