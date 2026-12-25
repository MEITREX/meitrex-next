import type { CreateItem } from "@/components/form-sections/item/ItemFormSection";
import {
  exerciseLabel,
  formatCredits,
  parseCredits,
  subexerciseLabel,
} from "../grading/model";

/** Sent for new parts: the server makes the item and answers with its id. */
const NEW_ITEM_ID = "00000000-0000-0000-0000-000000000000";

/** An exercise or subexercise while it is being edited. */
export type PartDraft = {
  /** Only for React. */
  key: string;
  /** Missing until the server has stored the part. */
  itemId?: string;
  number: string;
  credits: string;
  skills: CreateItem;
  /** Untouched skills are not sent, so the server keeps them. */
  skillsChanged: boolean;
};

export type ExerciseDraft = PartDraft & { subexercises: PartDraft[] };

type StoredItem = {
  readonly id: string;
  readonly associatedBloomLevels: readonly CreateItem["associatedBloomLevels"][number][];
  readonly associatedSkills: readonly CreateItem["associatedSkills"][number][];
};

type StoredExercise = {
  readonly itemId: string;
  readonly number?: string | null;
  readonly totalExerciseCredits: number;
  readonly subexercises: readonly {
    readonly itemId: string;
    readonly number?: string | null;
    readonly totalSubexerciseCredits: number;
  }[];
};

let lastKey = 0;

export function emptyPart(number = ""): PartDraft {
  return {
    key: `part-${++lastKey}`,
    number,
    credits: "",
    skills: { associatedBloomLevels: [], associatedSkills: [] },
    skillsChanged: false,
  };
}

export function emptyExercise(): ExerciseDraft {
  return { ...emptyPart(), subexercises: [] };
}

export function toDraft(
  exercise: StoredExercise,
  items: readonly StoredItem[],
): ExerciseDraft {
  const part = (
    itemId: string,
    number: string | null | undefined,
    credits: number,
  ): PartDraft => {
    const item = items.find(({ id }) => id === itemId);
    return {
      ...emptyPart(number ?? ""),
      // stays the same when the exercises are loaded again
      key: itemId,
      itemId,
      credits: formatCredits(credits),
      skills: {
        associatedBloomLevels: [...(item?.associatedBloomLevels ?? [])],
        associatedSkills: (item?.associatedSkills ?? []).map(
          ({ skillName, skillCategory, isCustomSkill }) => ({
            skillName,
            skillCategory,
            isCustomSkill,
          }),
        ),
      },
    };
  };
  return {
    ...part(exercise.itemId, exercise.number, exercise.totalExerciseCredits),
    subexercises: exercise.subexercises.map((sub) =>
      part(sub.itemId, sub.number, sub.totalSubexerciseCredits),
    ),
  };
}

/** The same list with one entry in another place. */
export function moved<T>(list: readonly T[], from: number, to: number) {
  const result = [...list];
  result.splice(to, 0, ...result.splice(from, 1));
  return result;
}

/** Undefined if the text is no credits. */
export function creditsOf(text: string) {
  return parseCredits(text, Infinity).credits ?? undefined;
}

/** With subexercises an exercise is worth their sum. */
export function exerciseCredits(draft: ExerciseDraft) {
  if (draft.subexercises.length === 0) return creditsOf(draft.credits);
  const parts = draft.subexercises.map(({ credits }) => creditsOf(credits));
  return parts.some((credits) => credits === undefined)
    ? undefined
    : Number(formatCredits(parts.reduce<number>((a, b) => a + b!, 0)));
}

export function partLabels(draft: ExerciseDraft, index: number) {
  const exercise = exerciseLabel(draft, index);
  return {
    exercise,
    subexercises: draft.subexercises.map((part, partIndex) =>
      subexerciseLabel(exercise, part, partIndex),
    ),
  };
}

function common(part: PartDraft) {
  return {
    itemId: part.itemId ?? NEW_ITEM_ID,
    number: part.number.trim() || null,
    ...(part.skillsChanged && { item: part.skills }),
  };
}

/** Input to create or update an exercise; both have the same shape. */
export function toExerciseInput(draft: ExerciseDraft) {
  return {
    ...common(draft),
    totalExerciseCredits: exerciseCredits(draft) ?? 0,
    subexercises: draft.subexercises.map((part) => ({
      ...common(part),
      parentExerciseId: draft.itemId ?? NEW_ITEM_ID,
      totalSubexerciseCredits: creditsOf(part.credits) ?? 0,
    })),
  };
}
