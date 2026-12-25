import type {
  ResultPanelFragment$data,
  TestOutcome,
} from "@/__generated__/ResultPanelFragment.graphql";
import {
  CancelOutlined,
  CheckCircleOutlined,
  ExpandMore,
  ForumOutlined,
  HelpOutlineOutlined,
} from "@mui/icons-material";
import { Button } from "@mui/material";
import type { ReactNode } from "react";
import { plural } from "../format";

type Test = NonNullable<ResultPanelFragment$data["result"]>["tests"][number];

/** So many failed tests are unfolded at first; more would bury the rest. */
const OPEN_AT_FIRST = 3;

const PROBLEMS: Partial<Record<TestOutcome, { label: string; text?: string }>> =
  {
    FAILED: { label: "Failed" },
    NOT_RUN: {
      label: "Not run",
      text: "This test did not run, so it counts as failed.",
    },
    DUPLICATE: {
      label: "Reported twice",
      text: "This test reported more than one result, so it counts as failed.",
    },
  };

/** Tests that did not pass with their messages, then the passed ones. */
export function TestList({
  tests,
  forStaff,
  onAskTutor,
}: {
  tests: readonly Test[];
  forStaff: boolean;
  onAskTutor?: (test: string) => void;
}) {
  const passed = tests.filter((test) => test.outcome === "PASSED");
  const others = tests.filter((test) => test.outcome !== "PASSED");

  if (tests.length === 0) {
    return (
      <p className="text-fg-muted">
        {forStaff
          ? "There are no active tests."
          : "There are no test results to show yet."}
      </p>
    );
  }
  return (
    <div className="flex flex-col gap-2">
      {others.map((test, index) => (
        <Problem
          key={test.testCase.testId}
          test={test}
          isOpenAtFirst={index < OPEN_AT_FIRST}
          onAskTutor={onAskTutor}
        />
      ))}
      {passed.length > 0 && (
        <Foldable
          summary={
            <>
              <span className="inline-flex items-center gap-1 text-sm font-medium text-success">
                <CheckCircleOutlined fontSize="small" /> Passed
              </span>
              <span className="grow">{plural(passed.length, "test")}</span>
            </>
          }
        >
          <ul className="flex flex-col gap-1 font-mono text-sm">
            {passed.map((test) => (
              <li key={test.testCase.testId} className="wrap-anywhere">
                {test.testCase.name}
              </li>
            ))}
          </ul>
        </Foldable>
      )}
    </div>
  );
}

function Problem({
  test,
  isOpenAtFirst,
  onAskTutor,
}: {
  test: Test;
  isOpenAtFirst: boolean;
  onAskTutor?: (test: string) => void;
}) {
  const { label, text } = PROBLEMS[test.outcome] ?? { label: "Unknown" };
  return (
    <Foldable
      isOpenAtFirst={isOpenAtFirst}
      summary={
        <>
          <span
            className={`inline-flex items-center gap-1 text-sm font-medium ${
              test.outcome === "FAILED" ? "text-error" : "text-warning"
            }`}
          >
            {test.outcome === "FAILED" ? (
              <CancelOutlined fontSize="small" />
            ) : (
              <HelpOutlineOutlined fontSize="small" />
            )}
            {label}
          </span>
          <span className="min-w-0 grow basis-40 font-mono text-sm font-medium wrap-anywhere">
            {test.testCase.name}
          </span>
        </>
      }
    >
      {text && <p className="text-sm">{text}</p>}
      {test.message ? (
        <pre className="font-mono text-[13px]/5 whitespace-pre-wrap wrap-anywhere">
          {test.message}
        </pre>
      ) : (
        !text && (
          <p className="text-sm text-fg-muted">The test gave no message.</p>
        )
      )}
      {onAskTutor && (
        <Button
          startIcon={<ForumOutlined />}
          sx={{ alignSelf: "flex-start", ml: -1.5 }}
          onClick={() => onAskTutor(test.testCase.name)}
        >
          Ask the tutor about this test
        </Button>
      )}
    </Foldable>
  );
}

/** Outlined row that unfolds. */
export function Foldable({
  summary,
  children,
  isOpenAtFirst = false,
}: {
  summary: ReactNode;
  children: ReactNode;
  isOpenAtFirst?: boolean;
}) {
  return (
    <details
      open={isOpenAtFirst}
      className="group rounded-control border border-line-strong"
    >
      <summary className="flex min-h-12 cursor-pointer list-none items-center gap-2 rounded-control px-3.5 py-2 hover:bg-surface-hover [&::-webkit-details-marker]:hidden">
        <span className="flex min-w-0 grow flex-wrap items-center gap-x-2.5 gap-y-0.5">
          {summary}
        </span>
        <ExpandMore className="flex-none text-fg-muted group-open:rotate-180" />
      </summary>
      <div className="flex flex-col gap-2 px-3.5 pt-1 pb-3">{children}</div>
    </details>
  );
}
