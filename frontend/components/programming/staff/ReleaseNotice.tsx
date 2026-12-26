import type {
  BuildState,
  TestVisibility,
} from "@/__generated__/StudentTableFragment.graphql";
import { Alert } from "@mui/material";
import { isOpen } from "../build/BuildState";
import { formatDate, formatNumber, isPast, plural } from "../format";

type Participation = {
  readonly dueDate?: string | null;
  readonly counted?: {
    readonly build: { readonly state: BuildState };
    readonly result?: {
      readonly buildFailed: boolean;
      readonly unreleasedTests: number;
    } | null;
  } | null;
};

type Setup = {
  readonly hiddenTests?: string | null;
  readonly testCases: readonly {
    readonly active: boolean;
    readonly heldBack: boolean;
    readonly visibility: TestVisibility;
  }[];
};

/**
 * How far the hidden tests are, or null if there is nothing to say. The server
 * runs them for the hand-ins that count after the last due date, and releases
 * the results when all are done. Code that did not build is not built again. It
 * also runs them, before the due date, when staff stop holding them back.
 */
export function releaseOf(
  participations: readonly Participation[],
  { hiddenTests, testCases }: Setup,
  dueDate: string | null | undefined,
) {
  const isHoldingBack = !!dueDate && !!hiddenTests;
  const lastDueDate = participations
    .flatMap(({ dueDate }) => dueDate ?? [])
    .reduce((a, b) => (Date.parse(a) > Date.parse(b) ? a : b), "");
  const isOver = !!lastDueDate && isPast(lastDueDate);

  const active = testCases.filter((test) => test.active);
  const held = active.filter((test) => test.heldBack);
  const isForStaff =
    held.length > 0 && held.every((test) => test.visibility === "NEVER");
  /** So many tests wait for the due date; if more are missing, some wait no longer. */
  const later = active.filter(
    ({ heldBack, visibility }) =>
      visibility === "AFTER_DUE_DATE" || (heldBack && visibility !== "NEVER"),
  ).length;

  const handIns = participations.flatMap(({ counted }) =>
    counted?.result && !counted.result.buildFailed
      ? [
          {
            state: counted.build.state,
            missing: counted.result.unreleasedTests,
          },
        ]
      : [],
  );
  const isShownEarly =
    isHoldingBack && !isOver && handIns.some(({ missing }) => missing > later);
  const waiting = handIns.filter(({ state, missing }) =>
    isShownEarly
      ? missing > later
      : missing > 0 ||
        // These count for nothing, so the server doesn't report them missing.
        (isHoldingBack &&
          isForStaff &&
          isOver &&
          (isOpen(state) || state === "ERROR")),
  );
  if (waiting.length === 0) return null;
  const kind = !isHoldingBack
    ? "allShownEarly"
    : isShownEarly
      ? "someShownEarly"
      : isForStaff
        ? "forStaff"
        : "release";
  return {
    kind,
    lastDueDate,
    isRunning: kind !== "release" || isOver,
    total: handIns.length,
    done: handIns.length - waiting.length,
    failed: waiting.filter(({ state }) => state === "ERROR").length,
  } as const;
}

/** Whether something of a student is built now, also an older hand-in that counts. */
export const isBuilding = ({
  counted,
  submissions,
}: Participation & {
  readonly submissions: readonly {
    readonly build: { readonly state: BuildState };
  }[];
}) =>
  [...submissions, ...(counted ? [counted] : [])].some(({ build }) =>
    isOpen(build.state),
  );

const REASONS = {
  release:
    "The due date has passed, so the hand-ins that count are built once more, now with all tests.",
  forStaff:
    "The due date has passed, so the hand-ins that count are built once more, now with all tests.",
  allShownEarly:
    "Hidden tests are no longer held back, so the hand-ins that count are built once more, now with all tests.",
  someShownEarly:
    "Some hidden tests are no longer held back, so the hand-ins that count are built once more, now with these tests.",
};

/** Tells staff why points are not final yet. */
export function ReleaseNotice({
  participations,
  setup,
  dueDate,
}: {
  participations: readonly Participation[];
  setup: Setup;
  /** Of the exercise. */
  dueDate: string | null | undefined;
}) {
  const release = releaseOf(participations, setup, dueDate);
  if (!release) return null;
  const { kind, isRunning, lastDueDate, done, total, failed } = release;
  if (!isRunning) {
    return (
      <Alert severity="info" role="note">
        Hidden tests have not run yet, so the points are without them. They run
        when the due date has passed for everybody
        {lastDueDate && `, on ${formatDate(lastDueDate)}`}.
      </Alert>
    );
  }
  return (
    <>
      <Alert severity="info" role="note">
        <p className="font-medium">The hidden tests are running</p>
        <p>
          {REASONS[kind]} {formatNumber(done)} of {formatNumber(total)}{" "}
          {total === 1 ? "is" : "are"} done.{" "}
          {kind === "forStaff"
            ? "Only staff see the results of these tests, and they give no points."
            : "Points of hidden tests appear here one by one."}
          {kind === "release" &&
            " Students see them, and grades include them, when all are done."}
        </p>
      </Alert>
      {failed > 0 && (
        <Alert severity="warning" role="note">
          {plural(failed, "build")} ended with a system error
          {kind === "release"
            ? `, and the release waits for ${failed === 1 ? "it" : "them"}. MEITREX tries again after an hour. If you don’t want to wait, open the student and select “Build again”.`
            : ". Open the student and select “Build again”."}
        </Alert>
      )}
    </>
  );
}
