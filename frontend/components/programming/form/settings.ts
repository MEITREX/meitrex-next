import type {
  BuildNetwork,
  ProgrammingScoring,
  SubmissionPolicyKind,
  UpdateProgrammingExerciseInput,
} from "@/__generated__/useSaveExerciseMutation.graphql";
import type { Dayjs } from "dayjs";

export type Phase = {
  /** For React only. */
  key: number;
  name: string;
  script: string;
  /** One path per line. */
  resultPaths: string;
  studentLog: boolean;
  /** What students read if the phase fails and they can't see its log. */
  studentMessage: string;
};

/** The server shows the message only where students see neither log nor tests. */
export const usesStudentMessage = (phase: Phase) =>
  !phase.studentLog && !phase.resultPaths.trim();

/** Input fields that create and edit share. Numbers stay text while typed. */
export type Rules = {
  problemStatement: string;
  releaseDate: Dayjs | null;
  dueDate: Dayjs | null;
  scoring: ProgrammingScoring;
  policy: SubmissionPolicyKind;
  policyLimit: string;
  policyPenalty: string;
  localClone: boolean;
  eduide: boolean;
};

/** Input fields of the build, which exist after the exercise was created. */
export type BuildSettings = {
  buildImage: string;
  phases: Phase[];
  /** One path per line. */
  assignmentPaths: string;
  /** Directory in the tests repository, or empty. */
  hiddenTests: string;
  network: BuildNetwork;
  timeoutSeconds: string;
  cpuCores: string;
  memoryMb: string;
  eduideTemplate: string;
};

/** What the server uses for a new exercise. */
export const NEW_RULES: Rules = {
  problemStatement: "",
  releaseDate: null,
  dueDate: null,
  scoring: "LATEST",
  policy: "NONE",
  policyLimit: "",
  policyPenalty: "",
  localClone: true,
  eduide: true,
};

/** NaN if the text is empty or no number. */
export const toNumber = (text: string) =>
  text.trim() ? Number(text.trim().replace(",", ".")) : NaN;

export const isPositive = (text: string) => toNumber(text) > 0;

const isCount = (text: string) =>
  isPositive(text) && Number.isInteger(toNumber(text));

const toLines = (text: string) =>
  text
    .split("\n")
    .map((line) => line.trim())
    .filter(Boolean);

const toDirectory = (text: string) => text.trim().replace(/\/+$/, "");

/** The same names as on the server; "assignment" has the code of the student. */
const isDirectory = (path: string) =>
  /^[\w-][\w.-]*(\/[\w-][\w.-]*)*$/.test(path) &&
  path.split("/")[0] !== "assignment";

/** The first thing that has to be corrected, or null. */
export function problemWithRules(
  rules: Rules,
  ideAvailable: boolean,
): string | null {
  const { releaseDate, dueDate, policy } = rules;
  if (releaseDate && !releaseDate.isValid()) {
    return "The release date is not complete.";
  }
  if (dueDate && !dueDate.isValid()) return "The due date is not complete.";
  if (releaseDate && dueDate && !dueDate.isAfter(releaseDate)) {
    return "The due date must be after the release date.";
  }
  if (policy !== "NONE" && !isCount(rules.policyLimit)) {
    return "Enter how many hand-ins are allowed.";
  }
  if (policy === "PENALTY" && !isPositive(rules.policyPenalty)) {
    return "Enter how many points a further hand-in costs.";
  }
  if (!rules.localClone && !(rules.eduide && ideAvailable)) {
    return ideAvailable
      ? "Allow EduIDE or cloning, so that students can work on the exercise."
      : "Allow cloning, so that students can work on the exercise.";
  }
  return null;
}

export function problemWithBuild(build: BuildSettings): string | null {
  if (!build.buildImage.trim()) return "Enter the image for the build.";
  if (build.phases.length === 0) return "A build needs at least one phase.";
  const names = build.phases.map((phase) => phase.name.trim());
  if (names.some((name) => !/^[a-z][a-z0-9-]{0,29}$/.test(name))) {
    return "Names of phases start with a small letter and have only small letters, digits and hyphens.";
  }
  if (new Set(names).size < names.length) {
    return "Two phases have the same name.";
  }
  if (build.phases.some((phase) => !phase.script.trim())) {
    return "Every phase needs a script.";
  }
  if (build.phases.some((phase) => phase.studentMessage.length > 1000)) {
    return "A hint for students has at most 1000 characters.";
  }
  if (build.phases.every((phase) => toLines(phase.resultPaths).length === 0)) {
    return "One phase must say where its test results are.";
  }
  if (toLines(build.assignmentPaths).length === 0) {
    return "Enter which directories of the student's repository are used.";
  }
  const hiddenTests = toDirectory(build.hiddenTests);
  if (hiddenTests && !isDirectory(hiddenTests)) {
    return "Enter the directory with hidden tests like tests/hidden.";
  }
  if (
    !isCount(build.timeoutSeconds) ||
    !isPositive(build.cpuCores) ||
    !isCount(build.memoryMb)
  ) {
    return "Enter the limits for time, CPU and memory.";
  }
  return null;
}

type Input = UpdateProgrammingExerciseInput;

function rulesToInput(rules: Rules): Input {
  const { policy } = rules;
  return {
    problemStatement: rules.problemStatement,
    releaseDate: rules.releaseDate?.toISOString() ?? null,
    dueDate: rules.dueDate?.toISOString() ?? null,
    scoring: rules.scoring,
    policy,
    policyLimit: policy === "NONE" ? null : toNumber(rules.policyLimit),
    policyPenalty: policy === "PENALTY" ? toNumber(rules.policyPenalty) : null,
    localClone: rules.localClone,
    eduide: rules.eduide,
  };
}

function buildToInput(build: BuildSettings): Input {
  return {
    buildImage: build.buildImage.trim(),
    buildPhases: build.phases.map((phase) => ({
      name: phase.name.trim(),
      script: phase.script,
      resultPaths: toLines(phase.resultPaths),
      studentLog: phase.studentLog,
      // An empty text removes the message, null would keep it.
      studentMessage: phase.studentMessage.trim(),
    })),
    assignmentPaths: toLines(build.assignmentPaths),
    hiddenTests: toDirectory(build.hiddenTests) || null,
    network: build.network,
    timeoutSeconds: toNumber(build.timeoutSeconds),
    cpuMillis: Math.round(toNumber(build.cpuCores) * 1000),
    memoryMb: toNumber(build.memoryMb),
    eduideTemplate: build.eduideTemplate.trim() || null,
  };
}

/**
 * Only what differs. An unchanged build then starts no new builds, and an
 * unchanged due date is no attempt to move it after the results were shown.
 */
function difference(before: Input, after: Input): Input {
  return Object.fromEntries(
    Object.entries(after).filter(
      ([key, value]) =>
        JSON.stringify(value) !== JSON.stringify(before[key as keyof Input]),
    ),
  );
}

export const changedRules = (before: Rules, after: Rules) =>
  difference(rulesToInput(before), rulesToInput(after));

export const changedBuild = (before: BuildSettings, after: BuildSettings) =>
  difference(buildToInput(before), buildToInput(after));
