import type { ResultPanelFragment$key } from "@/__generated__/ResultPanelFragment.graphql";
import { Card } from "@/components/ui/Card";
import { CommitOutlined, VisibilityOffOutlined } from "@mui/icons-material";
import { Alert } from "@mui/material";
import { graphql, useFragment } from "react-relay";
import { formatDate, formatNumber, plural, shortSha } from "../format";
import { BuildLog } from "./BuildLog";
import { BuildState, explain, isOpen } from "./BuildState";
import { TestList } from "./TestList";

/** From this number on, one segment per test would be too narrow to see. */
const MAX_SEGMENTS = 40;

/** Points, tests and log of one submission. */
export function ResultPanel({
  _submission,
  totalCredits,
  isCounted = false,
  forStaff = false,
  onAskTutor,
}: {
  _submission: ResultPanelFragment$key;
  totalCredits: number;
  isCounted?: boolean;
  forStaff?: boolean;
  onAskTutor?: (test: string) => void;
}) {
  const submission = useFragment(
    // A test in a result has the id of the test case for staff, but maybe
    // another name. As `testId` it is not taken for the same object.
    graphql`
      fragment ResultPanelFragment on ProgrammingSubmission {
        id
        commitSha
        pushedAt
        build {
          submissionId
          state
          error
          ...BuildStateFragment
        }
        result {
          buildFailed
          credits
          maxCredits
          penalty
          unreleasedTests
          log
          tests {
            testCase {
              testId: id
              name
            }
            outcome
            message
            durationMs
          }
        }
      }
    `,
    _submission,
  );
  const { build, result } = submission;
  const explanation = explain(build.state);

  return (
    <div className="flex min-w-0 flex-col gap-4">
      {(explanation || isOpen(build.state)) && (
        <Alert
          severity={
            isOpen(build.state)
              ? "info"
              : build.state === "ERROR"
                ? "warning"
                : result?.buildFailed
                  ? "error"
                  : "info"
          }
          icon={false}
        >
          <BuildState _build={build} />
          {explanation && <p>{explanation}</p>}
          {forStaff && build.error && (
            <p className="wrap-anywhere">Reason: {build.error}</p>
          )}
          {isOpen(build.state) && result && (
            <p>Until it is done you see the result of the build before.</p>
          )}
        </Alert>
      )}

      <Card muted as="section" aria-label="Summary">
        {result && (
          <div className="mb-3 grid gap-x-8 gap-y-4 sm:grid-cols-2">
            {!result.buildFailed && (
              <TestSummary
                total={result.tests.length}
                passed={
                  result.tests.filter((t) => t.outcome === "PASSED").length
                }
              />
            )}
            <PointSummary
              credits={result.credits}
              maxCredits={result.maxCredits}
            />
          </div>
        )}
        {result && result.penalty > 0 && (
          <p className="text-sm">
            {plural(result.penalty, "point")} deducted for further hand-ins.
          </p>
        )}
        {result && !result.buildFailed && result.unreleasedTests > 0 && (
          <p className="flex items-start gap-1.5 text-sm">
            <VisibilityOffOutlined fontSize="small" className="text-fg-muted" />
            <span>
              {plural(result.unreleasedTests, "more test")} ran already. The
              results are shown after the due date and can give up to{" "}
              {plural(totalCredits - result.maxCredits, "more point")}.
            </span>
          </p>
        )}
        <p className="flex flex-wrap items-center gap-x-2 text-sm text-fg-muted">
          <CommitOutlined fontSize="small" />
          <code
            className="font-mono text-fg"
            title={submission.commitSha}
            aria-label={`Commit ${submission.commitSha}`}
          >
            {shortSha(submission.commitSha)}
          </code>
          <span>pushed {formatDate(submission.pushedAt)}</span>
          {isCounted && <CountsChip />}
        </p>
      </Card>

      {result && !result.buildFailed && (
        <TestList
          tests={result.tests}
          forStaff={forStaff}
          onAskTutor={onAskTutor}
        />
      )}
      {result && (
        <BuildLog
          log={result.log}
          isOpenAtFirst={result.buildFailed}
          forStaff={forStaff}
        />
      )}
    </div>
  );
}

/** Marks the submission whose points count. */
export function CountsChip() {
  return (
    <span className="rounded-full bg-success-soft px-2 py-0.5 text-xs font-medium whitespace-nowrap text-success">
      Counts
    </span>
  );
}

function TestSummary({ passed, total }: { passed: number; total: number }) {
  return (
    <div className="flex flex-col gap-2">
      <h3 className="text-sm text-fg-muted">Automated tests</h3>
      <p>
        <span className="text-[28px]/8 font-medium">
          {passed} of {total}
        </span>{" "}
        passed
      </p>
      {total > 0 && total <= MAX_SEGMENTS ? (
        <div aria-hidden className="flex gap-1">
          {Array.from({ length: total }, (_, index) => (
            <span
              key={index}
              className={`h-2 min-w-0 flex-1 rounded-[3px] ${
                index < passed
                  ? "bg-success-light"
                  : "border-2 border-error bg-surface"
              }`}
            />
          ))}
        </div>
      ) : (
        <Bar share={total ? passed / total : 0} />
      )}
    </div>
  );
}

function PointSummary({
  credits,
  maxCredits,
}: {
  credits: number;
  maxCredits: number;
}) {
  return (
    <div className="flex flex-col gap-2">
      <h3 className="text-sm text-fg-muted">Points</h3>
      <p>
        <span className="text-[28px]/8 font-medium">
          {formatNumber(credits)} of {formatNumber(maxCredits)}
        </span>{" "}
        points
      </p>
      <Bar share={maxCredits ? credits / maxCredits : 0} />
    </div>
  );
}

function Bar({ share }: { share: number }) {
  return (
    <div
      aria-hidden
      className="h-2 overflow-hidden rounded-full bg-line-strong"
    >
      <div
        className="h-full rounded-full bg-primary"
        style={{ width: `${Math.min(share, 1) * 100}%` }}
      />
    </div>
  );
}
