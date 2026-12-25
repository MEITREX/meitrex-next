import type { questionDataFragment$key } from "@/__generated__/questionDataFragment.graphql";
import type {
  BloomLevel,
  questionDataItemFragment$key,
} from "@/__generated__/questionDataItemFragment.graphql";
import { contentOrNull } from "@/components/rich-text/slateText";
import type { Item } from "@/components/form-sections/item/ItemFormSection";
import { graphql, readInlineData } from "react-relay";

const questionFragment = graphql`
  fragment questionDataFragment on Question @inline {
    itemId
    number
    type
    hint
    ... on MultipleChoiceQuestion {
      text
      answers {
        answerId
        answerText
        correct
        feedback
      }
      item {
        ...questionDataItemFragment
      }
    }
    ... on ClozeQuestion {
      clozeElements {
        __typename
        ... on ClozeTextElement {
          text
        }
        ... on ClozeBlankElement {
          correctAnswer
          feedback
        }
      }
      additionalWrongAnswers
      allBlanks
      showBlanksList
      item {
        ...questionDataItemFragment
      }
    }
    ... on AssociationQuestion {
      text
      correctAssociations {
        left
        right
        feedback
      }
      leftSide
      rightSide
      item {
        ...questionDataItemFragment
      }
    }
    ... on ExactAnswerQuestion {
      text
      correctAnswers
      caseSensitive
      feedback
      item {
        ...questionDataItemFragment
      }
    }
    ... on NumericQuestion {
      text
      correctAnswer
      tolerance
      feedback
      item {
        ...questionDataItemFragment
      }
    }
    ... on SelfAssessmentQuestion {
      text
      solutionSuggestion
      item {
        ...questionDataItemFragment
      }
    }
  }
`;

const itemFragment = graphql`
  fragment questionDataItemFragment on Item @inline {
    id
    associatedBloomLevels
    associatedSkills {
      id
      skillName
      skillCategory
      isCustomSkill
    }
  }
`;

type Base = {
  id: string;
  /** Position in the question pool, starting at 1. */
  number: number;
  hint: string | null;
  item: Item;
};

export type MultipleChoiceData = Base & {
  type: "MULTIPLE_CHOICE";
  text: string;
  answers: {
    id: string;
    text: string;
    correct: boolean;
    feedback: string | null;
  }[];
};

export type ClozeElementData =
  | { kind: "text"; text: string }
  | { kind: "blank"; correctAnswer: string; feedback: string | null };

export type ClozeData = Base & {
  type: "CLOZE";
  elements: ClozeElementData[];
  wrongAnswers: string[];
  /** All answers to choose from; empty if they have to be typed. */
  options: string[];
  showBlanksList: boolean;
};

export type AssociationData = Base & {
  type: "ASSOCIATION";
  text: string;
  pairs: { left: string; right: string; feedback: string | null }[];
  leftSide: string[];
  rightSide: string[];
};

export type ExactAnswerData = Base & {
  type: "EXACT_ANSWER";
  text: string;
  correctAnswers: string[];
  caseSensitive: boolean;
  feedback: string | null;
};

export type NumericData = Base & {
  type: "NUMERIC";
  text: string;
  correctAnswer: number;
  tolerance: number;
  feedback: string | null;
};

export type SelfAssessmentData = Base & {
  type: "SELF_ASSESSMENT";
  text: string;
  solutionSuggestion: string;
};

/**
 * A question with all its fields. Students get it without solutions before they
 * have submitted; the fields then hold placeholders (see `Quiz.solutionsHidden`
 * in the schema). Nothing may judge an answer with them before the correction.
 */
export type QuestionData =
  | MultipleChoiceData
  | ClozeData
  | AssociationData
  | ExactAnswerData
  | NumericData
  | SelfAssessmentData;

export type QuestionKind = QuestionData["type"];

export const QUESTION_KIND_LABELS: Record<QuestionKind, string> = {
  MULTIPLE_CHOICE: "Multiple choice",
  CLOZE: "Cloze",
  ASSOCIATION: "Association",
  EXACT_ANSWER: "Exact answer",
  NUMERIC: "Number",
  SELF_ASSESSMENT: "Self-assessment",
};

/** Reads the fragment; null for question types this version does not know. */
export function readQuestion(
  ref: questionDataFragment$key,
): QuestionData | null {
  const data = readInlineData(questionFragment, ref);
  const base: Base = {
    id: data.itemId,
    number: data.number,
    hint: contentOrNull(data.hint),
    item: readItem(data.itemId, data.item),
  };
  const text = data.text ?? "";
  const feedback = contentOrNull(data.feedback);

  switch (data.type) {
    case "MULTIPLE_CHOICE":
      return {
        ...base,
        type: data.type,
        text,
        answers: (data.answers ?? []).map((answer) => ({
          id: answer.answerId,
          text: answer.answerText,
          correct: answer.correct,
          feedback: contentOrNull(answer.feedback),
        })),
      };
    case "CLOZE":
      return {
        ...base,
        type: data.type,
        elements: (data.clozeElements ?? []).map((element) =>
          element.__typename === "ClozeBlankElement"
            ? {
                kind: "blank",
                correctAnswer: element.correctAnswer,
                feedback: contentOrNull(element.feedback),
              }
            : {
                kind: "text",
                text:
                  element.__typename === "ClozeTextElement" ? element.text : "",
              },
        ),
        wrongAnswers: [...(data.additionalWrongAnswers ?? [])],
        options: [...(data.allBlanks ?? [])],
        showBlanksList: data.showBlanksList ?? false,
      };
    case "ASSOCIATION":
      return {
        ...base,
        type: data.type,
        text,
        pairs: (data.correctAssociations ?? []).map((pair) => ({
          left: pair.left,
          right: pair.right,
          feedback: contentOrNull(pair.feedback),
        })),
        leftSide: [...(data.leftSide ?? [])],
        rightSide: [...(data.rightSide ?? [])],
      };
    case "EXACT_ANSWER":
      return {
        ...base,
        type: data.type,
        text,
        correctAnswers: [...(data.correctAnswers ?? [])],
        caseSensitive: data.caseSensitive ?? false,
        feedback,
      };
    case "NUMERIC":
      return {
        ...base,
        type: data.type,
        text,
        correctAnswer: data.correctAnswer ?? 0,
        tolerance: data.tolerance ?? 0,
        feedback,
      };
    case "SELF_ASSESSMENT":
      return {
        ...base,
        type: data.type,
        text,
        solutionSuggestion: data.solutionSuggestion ?? "",
      };
    default:
      return null;
  }
}

export function readQuestions(
  refs: readonly questionDataFragment$key[],
): QuestionData[] {
  return refs
    .map(readQuestion)
    .filter((question): question is QuestionData => question !== null);
}

function readItem(
  id: string,
  ref: questionDataItemFragment$key | null | undefined,
): Item {
  const item = ref ? readInlineData(itemFragment, ref) : null;
  return {
    id,
    associatedBloomLevels: [
      ...(item?.associatedBloomLevels ?? []),
    ] as BloomLevel[],
    associatedSkills: (item?.associatedSkills ?? []).map((skill) => ({
      ...skill,
    })),
  };
}
