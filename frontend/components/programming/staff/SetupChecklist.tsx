import type {
  SetupChecklistFragment$data,
  SetupChecklistFragment$key,
} from "@/__generated__/SetupChecklistFragment.graphql";
import {
  CheckCircleOutlined,
  ErrorOutlined,
  HourglassEmptyOutlined,
  InfoOutlined,
  RadioButtonUncheckedOutlined,
} from "@mui/icons-material";
import { Alert } from "@mui/material";
import type { ReactNode } from "react";
import { graphql, useFragment } from "react-relay";
import { isOpen } from "../build/BuildState";
import { formatDate, isPast, plural } from "../format";

type Status = "done" | "waiting" | "problem" | "open" | "hint";
type Step = { title: string; status: Status; text?: string };
type Exercise = SetupChecklistFragment$data;

const STATUS: Record<Status, { word: string; icon: ReactNode; tone: string }> =
  {
    done: {
      word: "Done",
      icon: <CheckCircleOutlined />,
      tone: "text-success",
    },
    waiting: {
      word: "In progress",
      icon: <HourglassEmptyOutlined />,
      tone: "text-info",
    },
    problem: {
      word: "Problem",
      icon: <ErrorOutlined />,
      tone: "text-error",
    },
    open: {
      word: "Missing",
      icon: <RadioButtonUncheckedOutlined />,
      tone: "text-fg-muted",
    },
    hint: { word: "Hint", icon: <InfoOutlined />, tone: "text-warning" },
  };

/** Says whether students can start, and what is missing until then. */
export function SetupChecklist({
  _exercise,
}: {
  _exercise: SetupChecklistFragment$key;
}) {
  const exercise = useFragment(
    graphql`
      fragment SetupChecklistFragment on ProgrammingExercise {
        ready
        releaseDate
        dueDate
        problemStatement
        setup {
          testCases {
            id
            active
            visibility
          }
          templateBuild {
            id
            build {
              submissionId
              state
              error
            }
            result {
              buildFailed
              # not "id", see ResultPanelFragment
              tests {
                testCase {
                  testId: id
                  name
                }
                outcome
              }
            }
          }
          solutionBuild {
            id
            build {
              submissionId
              state
              error
            }
            result {
              buildFailed
              tests {
                testCase {
                  testId: id
                  name
                }
                outcome
              }
            }
          }
        }
      }
    `,
    _exercise,
  );
  const { required, recommended } = steps(exercise);
  const isComplete = required.every((step) => step.status === "done");
  const isReleased = !exercise.releaseDate || isPast(exercise.releaseDate);
  const isOver = !!exercise.dueDate && isPast(exercise.dueDate);

  return (
    <section className="flex flex-col gap-3" aria-labelledby="checklist">
      <h2 id="checklist" className="text-[19px]/6 font-medium">
        {exercise.ready ? "The exercise is ready" : "Before students can start"}
      </h2>
      {!exercise.ready ? (
        <Alert severity="info">
          Students can&apos;t start until the solution has passed all tests
          once.
        </Alert>
      ) : !isComplete && required.some((step) => step.status === "problem") ? (
        <Alert severity="warning">
          Students can work on the exercise, but the newest state of the
          solution has a problem.
        </Alert>
      ) : (
        <Alert severity="success">
          {isOver
            ? "The due date has passed."
            : isReleased
              ? "Students can start."
              : `Students can start from ${formatDate(exercise.releaseDate!)}.`}
        </Alert>
      )}
      <ol className="divide-y divide-line rounded-card border border-line-strong">
        {[...required, ...recommended].map((step) => (
          <StepRow
            key={step.title}
            step={step}
            isRecommended={recommended.includes(step)}
          />
        ))}
      </ol>
    </section>
  );
}

function StepRow({
  step,
  isRecommended,
}: {
  step: Step;
  isRecommended: boolean;
}) {
  const { word, icon, tone } = STATUS[step.status];
  return (
    <li className="flex items-start gap-3 px-4 py-3">
      <span className={`flex-none ${tone}`}>{icon}</span>
      <div className="min-w-0 grow">
        <p className="flex flex-wrap items-center gap-x-2">
          <span className="font-medium">{step.title}</span>
          {isRecommended && (
            <span className="text-sm text-fg-muted">recommended</span>
          )}
        </p>
        {step.text && (
          <p className="text-sm text-fg-muted wrap-anywhere">{step.text}</p>
        )}
      </div>
      <span className={`flex-none text-sm font-medium ${tone}`}>{word}</span>
    </li>
  );
}

function steps(exercise: Exercise): { required: Step[]; recommended: Step[] } {
  const { testCases, solutionBuild, templateBuild } = exercise.setup!;
  const counting = new Set(
    testCases
      .filter((test) => test.active && test.visibility !== "NEVER")
      .map((test) => test.id),
  );
  const countingTests = (build: typeof solutionBuild) =>
    build?.result?.tests.filter((test) => counting.has(test.testCase.testId)) ??
    [];

  const solution = buildStep("The solution builds", solutionBuild);
  const failed = countingTests(solutionBuild).filter(
    (test) => test.outcome !== "PASSED",
  );
  const passes =
    solution.status === "done" && counting.size > 0 && failed.length === 0;

  const template = buildStep("The template builds", templateBuild);
  // Empty until the tests are known, which come from the solution.
  const templateTests = countingTests(templateBuild);
  if (
    template.status === "done" &&
    templateTests.length > 0 &&
    templateTests.every((test) => test.outcome === "PASSED")
  ) {
    template.status = "hint";
    template.text =
      "The template passes all tests already, so students would get all points without any work.";
  } else if (template.status === "problem") {
    template.text += " Students would start with code that does not build.";
  }

  return {
    required: [
      solution,
      {
        title: "There are tests that count",
        ...(counting.size > 0
          ? { status: "done", text: `${plural(counting.size, "test")} found.` }
          : {
              status: solution.status === "waiting" ? "waiting" : "open",
              text: "The list of tests comes from the build of the solution. Push tests to the tests repository.",
            }),
      },
      {
        title: "The solution passes all tests that count",
        ...(passes
          ? { status: "done" }
          : solution.status === "waiting"
            ? { status: "waiting" }
            : solution.status === "done" && failed.length > 0
              ? {
                  status: "problem",
                  text: `Not passed: ${names(failed)}. Correct the solution or the tests.`,
                }
              : { status: "open" }),
      },
    ],
    recommended: [
      template,
      {
        title: "The task is described",
        ...(exercise.problemStatement.trim()
          ? { status: "done" }
          : { status: "open", text: "Choose Edit to write it." }),
      },
    ],
  };
}

function buildStep(
  title: string,
  submission: NonNullable<Exercise["setup"]>["solutionBuild"],
): Step {
  const state = submission?.build.state;
  if (!submission || !state) return { title, status: "open" };
  if (isOpen(state)) return { title, status: "waiting" };
  switch (state) {
    case "SUCCEEDED":
      return { title, status: "done" };
    case "TIMED_OUT":
      return {
        title,
        status: "problem",
        text: "The build was stopped at its time limit.",
      };
    case "BUILD_FAILED":
      return {
        title,
        status: "problem",
        text: "The build failed. Its log below says why.",
      };
    default:
      return {
        title,
        status: "problem",
        text: [
          "The build system had a problem.",
          submission.build.error,
          "Start the build again below.",
        ]
          .filter(Boolean)
          .join(" "),
      };
  }
}

function names(
  tests: readonly { readonly testCase: { readonly name: string } }[],
) {
  const shown = tests.slice(0, 5).map((test) => test.testCase.name);
  const rest = tests.length - shown.length;
  return shown.join(", ") + (rest > 0 ? ` and ${rest} more` : "");
}
