/** What an empty editor starts with, the same as START_DIAGRAM in UmlExerciseService.kt. Classes without a position overlap. */
export const START_DIAGRAM = `classDiagram {
    class("Person") {
        public {
            name : string
        }
    } layout {
        pos = apos(0, 0)
    }

    class("Book") {
        public {
            title : string
        }
    } layout {
        pos = apos(400, 0)
    }

    Person -- Book
}`;

/** The stored code, or the example if nothing was drawn yet. */
export function codeOrExample(stored: string | undefined) {
  return stored?.trim() ? stored : START_DIAGRAM;
}

export type Feedback = {
  readonly comment: string;
  readonly points: number;
  readonly gradedByTutor: boolean;
  /** The points count only once a tutor confirms them. */
  readonly provisional: boolean;
};

export type Attempt = {
  readonly id: string;
  readonly submittedAt?: string | null;
  readonly evaluationStatus?: string | null;
  readonly feedback?: Feedback | null;
};

export type Scoring = {
  readonly totalPoints: number;
  readonly requiredPercentage?: number | null;
};

export type AttemptState =
  /** Not handed in. */
  | "draft"
  /** The automatic evaluation is working on it. */
  | "evaluating"
  /** The automatic evaluation gave up. */
  | "failed"
  /** Nothing evaluates it, so a tutor has to. */
  | "waiting"
  | "graded";

export function stateOf(attempt: Attempt | undefined): AttemptState {
  if (!attempt?.submittedAt) return "draft";
  const { evaluationStatus, feedback } = attempt;
  if (evaluationStatus === "ENQUEUED" || evaluationStatus === "PROCESSING") {
    return "evaluating";
  }
  if (feedback) return "graded";
  return evaluationStatus === "FAILED" ? "failed" : "waiting";
}

export function isPassed(
  points: number,
  { totalPoints, requiredPercentage }: Scoring,
) {
  // rounding errors of the percentage must not decide
  return points + 1e-6 >= totalPoints * (requiredPercentage ?? 0.5);
}

/** Points of the automatic evaluation that no tutor has looked at. */
export const isUnchecked = (attempt: Attempt | undefined) =>
  stateOf(attempt) === "graded" && !attempt!.feedback!.gradedByTutor;

/** The attempt that counts. The server sends them oldest first. */
export function latestSubmitted<T extends Attempt>(attempts: readonly T[]) {
  return attempts.findLast(({ submittedAt }) => submittedAt);
}
