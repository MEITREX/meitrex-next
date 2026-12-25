export type SubmissionTask = {
  readonly itemId: string;
  readonly name: string;
  readonly number: number;
  readonly maxScore: number;
};

export type SubmissionStatus = "pending" | "passed" | "failed" | (string & {});

export type SubmissionResult = {
  readonly status: SubmissionStatus;
  readonly results: readonly {
    readonly itemId: string;
    /** Null if nothing was entered, which is not the same as 0. */
    readonly score?: number | null;
  }[];
};

/** Whether somebody has started to grade. */
export function hasScores({ results }: SubmissionResult) {
  return results.some(({ score }) => score != null);
}

export function byNumber<T extends { readonly number: number }>(
  tasks: readonly T[],
) {
  return [...tasks].sort((a, b) => a.number - b.number);
}

export function maxPoints(tasks: readonly SubmissionTask[]) {
  return tasks.reduce((sum, { maxScore }) => sum + maxScore, 0);
}

/** Only whole points are possible. */
export function pointsOf(text: string, max: number): number | undefined {
  if (!/^\d+$/.test(text.trim())) return undefined;
  const points = Number(text);
  return points <= max ? points : undefined;
}

/** Whole number from 0 upwards. */
export function wholeNumberOf(text: string): number | undefined {
  return pointsOf(text, 2 ** 31 - 1);
}
