import type { SubmissionListFragment$key } from "@/__generated__/SubmissionListFragment.graphql";
import { AppDialog } from "@/components/ui/AppDialog";
import { ChevronRight } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment } from "react-relay";
import { formatDate, formatNumber, shortSha } from "../format";
import { BuildState } from "./BuildState";
import { CountsChip } from "./ResultPanel";
import { SubmissionDetails } from "./SubmissionDetails";

const SHOWN_AT_FIRST = 10;

/** All submissions, newest first. A click shows results and log. */
export function SubmissionList({
  _submissions,
  countedId,
  totalCredits,
  forStaff = false,
}: {
  _submissions: SubmissionListFragment$key;
  countedId: string | undefined;
  totalCredits: number;
  forStaff?: boolean;
}) {
  const submissions = useFragment(
    graphql`
      fragment SubmissionListFragment on ProgrammingSubmission
      @relay(plural: true) {
        id
        commitSha
        pushedAt
        build {
          submissionId
          state
          ...BuildStateFragment
        }
        result {
          credits
          maxCredits
        }
      }
    `,
    _submissions,
  );
  const [showsAll, setShowsAll] = useState(false);
  const [openId, setOpenId] = useState<string | null>(null);
  const open = submissions.find((submission) => submission.id === openId);

  return (
    <>
      <ul className="w-full divide-y divide-line overflow-hidden rounded-box border border-line-strong">
        {submissions
          .slice(0, showsAll ? undefined : SHOWN_AT_FIRST)
          .map((submission) => (
            <li key={submission.id}>
              <button
                type="button"
                onClick={() => setOpenId(submission.id)}
                className="flex min-h-14 w-full items-center gap-2 px-4 py-2 text-left hover:bg-surface-hover"
              >
                <span className="flex min-w-0 grow flex-wrap items-center gap-x-4 gap-y-0.5">
                  <span className="grow basis-full sm:basis-44">
                    {formatDate(submission.pushedAt)}{" "}
                    <code className="ml-1 font-mono text-sm text-fg-muted">
                      {shortSha(submission.commitSha)}
                    </code>
                  </span>
                  {submission.id === countedId && <CountsChip />}
                  <BuildState _build={submission.build} />
                  {submission.result && (
                    <span className="whitespace-nowrap">
                      {formatNumber(submission.result.credits)} of{" "}
                      {formatNumber(submission.result.maxCredits)} points
                    </span>
                  )}
                </span>
                <ChevronRight className="flex-none text-fg-muted" />
              </button>
            </li>
          ))}
      </ul>
      {!showsAll && submissions.length > SHOWN_AT_FIRST && (
        <Button onClick={() => setShowsAll(true)}>
          Show all {submissions.length}
        </Button>
      )}

      <AppDialog
        open={!!open}
        size="md"
        title={open ? `Hand-in of ${formatDate(open.pushedAt)}` : ""}
        onClose={() => setOpenId(null)}
      >
        {open && (
          <SubmissionDetails
            submissionId={open.id}
            buildState={open.build.state}
            totalCredits={totalCredits}
            isCounted={open.id === countedId}
            forStaff={forStaff}
          />
        )}
      </AppDialog>
    </>
  );
}
