import type { QuestionAnswerInput } from "@/__generated__/QuizPlayerSubmitMutation.graphql";
import { useCallback, useEffect, useState } from "react";
import { parseNumber } from "./parseNumber";
import type { QuestionData } from "./questionData";

/** What the user has entered for one question; only the fields of its type. */
export type Answer = {
  selectedAnswerIds?: string[];
  /** Answers by the index of the blank among all cloze elements. */
  blanks?: Record<number, string>;
  /** The chosen right side for each left side. */
  associations?: Record<string, string>;
  /** Exact answer and number as typed; own notes for a self-assessment. */
  text?: string;
  selfAssessedCorrect?: boolean;
  /** Self-assessment: the sample solution has been opened. */
  isSolutionOpen?: boolean;
};

export type AnswerState = "answered" | "incomplete" | "unanswered";

export function answerState(
  question: QuestionData,
  answer: Answer | undefined,
): AnswerState {
  switch (question.type) {
    case "MULTIPLE_CHOICE":
      return answer?.selectedAnswerIds?.length ? "answered" : "unanswered";
    case "CLOZE": {
      const blanks = question.elements.flatMap((element, i) =>
        element.kind === "blank" ? [i] : [],
      );
      return progress(
        blanks.filter((i) => answer?.blanks?.[i]?.trim()).length,
        blanks.length,
      );
    }
    case "ASSOCIATION":
      return progress(
        question.leftSide.filter((left) => answer?.associations?.[left]).length,
        question.leftSide.length,
      );
    case "EXACT_ANSWER":
      return answer?.text?.trim() ? "answered" : "unanswered";
    case "NUMERIC":
      if (!answer?.text?.trim()) return "unanswered";
      return parseNumber(answer.text) === null ? "incomplete" : "answered";
    case "SELF_ASSESSMENT":
      if (answer?.selfAssessedCorrect !== undefined) return "answered";
      return answer?.text?.trim() || answer?.isSolutionOpen
        ? "incomplete"
        : "unanswered";
  }
}

function progress(done: number, total: number): AnswerState {
  if (done === 0) return "unanswered";
  return done === total ? "answered" : "incomplete";
}

export function toAnswerInput(
  question: QuestionData,
  answer: Answer = {},
  usedHint: boolean,
): QuestionAnswerInput {
  const base = { questionId: question.id, usedHint };
  switch (question.type) {
    case "MULTIPLE_CHOICE":
      return { ...base, selectedAnswerIds: answer.selectedAnswerIds ?? [] };
    case "CLOZE":
      return {
        ...base,
        blanks: Object.entries(answer.blanks ?? {})
          .filter(([, value]) => value.trim())
          .map(([index, value]) => ({
            elementIndex: Number(index),
            answer: value,
          })),
      };
    case "ASSOCIATION":
      return {
        ...base,
        associations: Object.entries(answer.associations ?? {}).map(
          ([left, right]) => ({ left, right }),
        ),
      };
    case "EXACT_ANSWER":
      return { ...base, text: answer.text ?? "" };
    case "NUMERIC":
      return { ...base, number: parseNumber(answer.text ?? "") };
    case "SELF_ASSESSMENT":
      // The notes stay in the browser: nobody would read them.
      return {
        ...base,
        selfAssessedCorrect: answer.selfAssessedCorrect ?? false,
      };
  }
}

export type QuizProgress = {
  answers: Record<string, Answer>;
  /** Opened hints by question; the text only if the AI wrote it. */
  hints: Record<string, string>;
  /** Index of the open question; the number of questions for the overview. */
  position: number;
};

const EMPTY: QuizProgress = { answers: {}, hints: {}, position: 0 };

/**
 * The answers of a quiz that is not submitted yet. They are kept in this
 * browser, so that nothing is lost when the page is reloaded.
 */
export function useQuizProgress(
  userId: string,
  quizId: string,
  questions: readonly QuestionData[],
  /** Used instead of the stored answers, after the questions have changed. */
  previous: QuizProgress | null,
) {
  const key = `meitrex-quiz:${userId}:${quizId}`;
  const [progress, setProgress] = useState(() =>
    load(key, questions, previous),
  );
  const [wasRestored] = useState(
    () => Object.keys(progress.answers).length > 0,
  );

  useEffect(() => {
    if (progress === EMPTY) return;
    try {
      localStorage.setItem(key, JSON.stringify(progress));
    } catch {
      // Storage is full or blocked: the quiz works, but not after a reload.
    }
  }, [key, progress]);

  const clear = useCallback(() => {
    try {
      localStorage.removeItem(key);
    } catch {
      // nothing was stored
    }
  }, [key]);

  return { progress, setProgress, clear, wasRestored };
}

function load(
  key: string,
  questions: readonly QuestionData[],
  previous: QuizProgress | null,
): QuizProgress {
  try {
    const stored = previous ?? JSON.parse(localStorage.getItem(key) ?? "null");
    if (!stored) return EMPTY;
    const answers: QuizProgress["answers"] = {};
    const hints: QuizProgress["hints"] = {};
    for (const question of questions) {
      const answer = stored.answers?.[question.id];
      if (answer) answers[question.id] = stillValid(question, answer);
      const hint = stored.hints?.[question.id];
      if (typeof hint === "string") hints[question.id] = hint;
    }
    const position = Math.min(Number(stored.position) || 0, questions.length);
    return { answers, hints, position };
  } catch {
    return EMPTY;
  }
}

/** Drops the parts that no longer fit, because a lecturer edited the question. */
function stillValid(question: QuestionData, answer: Answer): Answer {
  switch (question.type) {
    case "MULTIPLE_CHOICE":
      return {
        selectedAnswerIds: answer.selectedAnswerIds?.filter((id) =>
          question.answers.some((option) => option.id === id),
        ),
      };
    case "CLOZE":
      return {
        blanks: filterEntries(
          answer.blanks,
          (index, value) =>
            question.elements[Number(index)]?.kind === "blank" &&
            (!question.showBlanksList || question.options.includes(value)),
        ),
      };
    case "ASSOCIATION":
      return {
        associations: filterEntries(
          answer.associations,
          (left, right) =>
            question.leftSide.includes(left) &&
            question.rightSide.includes(right),
        ),
      };
    default:
      return answer;
  }
}

function filterEntries(
  record: Record<string, string> | undefined,
  isKept: (key: string, value: string) => boolean,
): Record<string, string> {
  return Object.fromEntries(
    Object.entries(record ?? {}).filter(([key, value]) => isKept(key, value)),
  );
}
