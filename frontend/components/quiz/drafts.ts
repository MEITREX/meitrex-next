import {
  contentOrNull,
  hasContent,
  trimRichText,
} from "@/components/rich-text/slateText";
import { parseNumber } from "./parseNumber";
import type { QuestionData, QuestionKind } from "./questionData";

/** `key` identifies an entry while others are moved or removed. */
type Keyed<T> = T & { key: number };

export type AnswerDraft = Keyed<{
  text: string;
  correct: boolean;
  feedback: string | null;
}>;
export type ClozeElementDraft = Keyed<
  | { kind: "text"; text: string }
  | { kind: "blank"; correctAnswer: string; feedback: string | null }
>;
export type PairDraft = Keyed<{
  left: string;
  right: string;
  feedback: string | null;
}>;

type Hint = { hint: string | null };

export type DraftOf<K extends QuestionKind> = Extract<
  QuestionDraft,
  { type: K }
>;

/** A question while it is edited. Numbers are kept as typed. */
export type QuestionDraft = Hint &
  (
    | { type: "MULTIPLE_CHOICE"; text: string; answers: AnswerDraft[] }
    | {
        type: "CLOZE";
        elements: ClozeElementDraft[];
        wrongAnswers: string[];
        showBlanksList: boolean;
      }
    | { type: "ASSOCIATION"; text: string; pairs: PairDraft[] }
    | {
        type: "EXACT_ANSWER";
        text: string;
        correctAnswers: string[];
        caseSensitive: boolean;
        feedback: string | null;
      }
    | {
        type: "NUMERIC";
        text: string;
        correctAnswer: string;
        tolerance: string;
        feedback: string | null;
      }
    | { type: "SELF_ASSESSMENT"; text: string; solutionSuggestion: string }
  );

let lastKey = 0;
export function withKey<T extends object>(value: T): Keyed<T> {
  return { ...value, key: ++lastKey };
}

export const emptyAnswer = () =>
  withKey({ text: "", correct: false, feedback: null });
export const emptyText = (): ClozeElementDraft =>
  withKey({ kind: "text", text: "" });
export const emptyBlank = (): ClozeElementDraft =>
  withKey({ kind: "blank", correctAnswer: "", feedback: null });
export const emptyPair = () => withKey({ left: "", right: "", feedback: null });

export function emptyDraft(type: QuestionKind): QuestionDraft {
  const hint = null;
  switch (type) {
    case "MULTIPLE_CHOICE":
      return { type, hint, text: "", answers: [emptyAnswer(), emptyAnswer()] };
    case "CLOZE":
      return {
        type,
        hint,
        elements: [emptyText(), emptyBlank()],
        wrongAnswers: [],
        showBlanksList: true,
      };
    case "ASSOCIATION":
      return { type, hint, text: "", pairs: [emptyPair(), emptyPair()] };
    case "EXACT_ANSWER":
      return {
        type,
        hint,
        text: "",
        correctAnswers: [],
        caseSensitive: false,
        feedback: null,
      };
    case "NUMERIC":
      return {
        type,
        hint,
        text: "",
        correctAnswer: "",
        tolerance: "0.01",
        feedback: null,
      };
    case "SELF_ASSESSMENT":
      return { type, hint, text: "", solutionSuggestion: "" };
  }
}

export function toDraft(question: QuestionData): QuestionDraft {
  const { hint } = question;
  switch (question.type) {
    case "MULTIPLE_CHOICE": {
      const { type, text, answers } = question;
      return {
        type,
        hint,
        text,
        answers: answers.map(({ text, correct, feedback }) =>
          withKey({ text, correct, feedback }),
        ),
      };
    }
    case "CLOZE": {
      const { type, elements, wrongAnswers, showBlanksList } = question;
      return {
        type,
        hint,
        elements: elements.map((element) => withKey(element)),
        wrongAnswers,
        showBlanksList,
      };
    }
    case "ASSOCIATION": {
      const { type, text, pairs } = question;
      return { type, hint, text, pairs: pairs.map((pair) => withKey(pair)) };
    }
    case "EXACT_ANSWER": {
      const { type, text, correctAnswers, caseSensitive, feedback } = question;
      return { type, hint, text, correctAnswers, caseSensitive, feedback };
    }
    case "NUMERIC": {
      const { type, text, correctAnswer, tolerance, feedback } = question;
      return {
        type,
        hint,
        text,
        correctAnswer: String(correctAnswer),
        tolerance: String(tolerance),
        feedback,
      };
    }
    case "SELF_ASSESSMENT": {
      const { type, text, solutionSuggestion } = question;
      return { type, hint, text, solutionSuggestion };
    }
  }
}

/** The server stores at most this many characters, formatting included. */
const MAX_SIDE_LENGTH = 255;

/** What has to be changed before the question can be saved. */
export function draftProblems(draft: QuestionDraft): string[] {
  const problems: (string | false)[] = [
    draft.type !== "CLOZE" &&
      !hasContent(draft.text) &&
      "Write the question text.",
  ];
  switch (draft.type) {
    case "MULTIPLE_CHOICE":
      problems.push(
        draft.answers.length < 2 && "Add at least two answers.",
        draft.answers.some(({ text }) => !hasContent(text)) &&
          "Write a text for every answer.",
        !draft.answers.some(({ correct }) => correct) &&
          "Mark at least one answer as right.",
      );
      break;
    case "CLOZE":
      problems.push(
        !draft.elements.some(({ kind }) => kind === "text") && "Add a text.",
        !draft.elements.some(({ kind }) => kind === "blank") && "Add a blank.",
        draft.elements.some((element) =>
          element.kind === "text"
            ? !hasContent(element.text)
            : !element.correctAnswer.trim(),
        ) && "Fill in every text and every blank.",
      );
      break;
    case "ASSOCIATION": {
      const lefts = draft.pairs.map(({ left }) => trimRichText(left));
      const rights = draft.pairs.map(({ right }) => trimRichText(right));
      const sides = [...lefts, ...rights];
      const isUnique = (values: string[]) =>
        new Set(values).size === values.length;
      const areFilled = sides.every(hasContent);
      problems.push(
        draft.pairs.length < 2 && "Add at least two pairs.",
        !areFilled && "Fill in both sides of every pair.",
        areFilled &&
          !(isUnique(lefts) && isUnique(rights)) &&
          "Every entry may occur only once on its side.",
        sides.some((side) => side.length > MAX_SIDE_LENGTH) &&
          "Shorten the long entries, or remove some of their formatting.",
      );
      break;
    }
    case "EXACT_ANSWER":
      problems.push(
        draft.correctAnswers.length === 0 && "Add at least one right answer.",
      );
      break;
    case "NUMERIC":
      problems.push(
        parseNumber(draft.correctAnswer) === null &&
          "Enter the right answer as a number.",
        (parseNumber(draft.tolerance) ?? 0) <= 0 &&
          "Enter a tolerance greater than 0.",
      );
      break;
    case "SELF_ASSESSMENT":
      problems.push(
        !hasContent(draft.solutionSuggestion) && "Write a sample solution.",
      );
      break;
  }
  return problems.filter((problem) => problem !== false);
}

/** The fields that the inputs for creating and for updating have in common. */
export const questionInput = {
  MULTIPLE_CHOICE: ({ text, hint, answers }: DraftOf<"MULTIPLE_CHOICE">) => ({
    text,
    hint: contentOrNull(hint),
    answers: answers.map(({ text, correct, feedback }) => ({
      answerText: text,
      correct,
      feedback: contentOrNull(feedback),
    })),
  }),
  CLOZE: (draft: DraftOf<"CLOZE">) => ({
    hint: contentOrNull(draft.hint),
    showBlanksList: draft.showBlanksList,
    // without a list there is nothing they could be shown in
    additionalWrongAnswers: draft.showBlanksList ? draft.wrongAnswers : [],
    clozeElements: draft.elements.map((element) =>
      element.kind === "text"
        ? { type: "TEXT" as const, text: element.text }
        : {
            type: "BLANK" as const,
            correctAnswer: element.correctAnswer.trim(),
            feedback: contentOrNull(element.feedback),
          },
    ),
  }),
  ASSOCIATION: ({ text, hint, pairs }: DraftOf<"ASSOCIATION">) => ({
    text,
    hint: contentOrNull(hint),
    correctAssociations: pairs.map(({ left, right, feedback }) => ({
      left: trimRichText(left),
      right: trimRichText(right),
      feedback: contentOrNull(feedback),
    })),
  }),
  EXACT_ANSWER: (draft: DraftOf<"EXACT_ANSWER">) => ({
    text: draft.text,
    hint: contentOrNull(draft.hint),
    correctAnswers: draft.correctAnswers,
    caseSensitive: draft.caseSensitive,
    feedback: contentOrNull(draft.feedback),
  }),
  NUMERIC: (draft: DraftOf<"NUMERIC">) => ({
    text: draft.text,
    hint: contentOrNull(draft.hint),
    correctAnswer: parseNumber(draft.correctAnswer) ?? 0,
    tolerance: parseNumber(draft.tolerance) ?? 0,
    feedback: contentOrNull(draft.feedback),
  }),
  SELF_ASSESSMENT: (draft: DraftOf<"SELF_ASSESSMENT">) => ({
    text: draft.text,
    hint: contentOrNull(draft.hint),
    solutionSuggestion: draft.solutionSuggestion,
  }),
};
