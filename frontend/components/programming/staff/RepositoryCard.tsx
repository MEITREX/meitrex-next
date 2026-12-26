import type { RepositoryCardBuildFragment$key } from "@/__generated__/RepositoryCardBuildFragment.graphql";
import type {
  ProgrammingRepositoryKind,
  RepositoryCardFragment$key,
} from "@/__generated__/RepositoryCardFragment.graphql";
import { AppDialog } from "@/components/ui/AppDialog";
import { Card } from "@/components/ui/Card";
import { AccountTreeOutlined } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment } from "react-relay";
import { BuildState } from "../build/BuildState";
import { SubmissionDetails } from "../build/SubmissionDetails";
import { useRequestBuild } from "../build/useRequestBuild";
import { shortSha } from "../format";
import { GitAccessPanel } from "../GitAccessPanel";
import { OpenIdeButton } from "../OpenIdeButton";

const KINDS: Partial<
  Record<ProgrammingRepositoryKind, { title: string; text: string }>
> = {
  TEMPLATE: {
    title: "Template",
    text: "The code that students start with. A later change reaches only students who have not started.",
  },
  SOLUTION: {
    title: "Solution",
    text: "Your sample solution. Students never see it. Its build finds the tests.",
  },
  TESTS: {
    title: "Tests",
    text: "The tests and the build files. Students can't open it.",
  },
};

/** One of the three repositories of staff: ways to open it and its build. */
export function RepositoryCard({
  _repository,
  _build,
  assessmentId,
  ideAvailable,
  totalCredits,
  onChange,
}: {
  _repository: RepositoryCardFragment$key;
  /** The tests have no build of their own. */
  _build: RepositoryCardBuildFragment$key | null | undefined;
  assessmentId: string;
  ideAvailable: boolean;
  totalCredits: number;
  onChange: () => Promise<void>;
}) {
  const repository = useFragment(
    graphql`
      fragment RepositoryCardFragment on ProgrammingRepository {
        id
        kind
        cloneUrl
        headCommit
      }
    `,
    _repository,
  );
  const submission = useFragment(
    graphql`
      fragment RepositoryCardBuildFragment on ProgrammingSubmission {
        id
        build {
          submissionId
          state
          ...BuildStateFragment
        }
      }
    `,
    _build ?? null,
  );
  const [showsClone, setShowsClone] = useState(false);
  const [showsResult, setShowsResult] = useState(false);
  const [ideError, setIdeError] = useState<string | null>(null);
  const build = useRequestBuild(repository.id, onChange);

  const { title, text } = KINDS[repository.kind] ?? {
    title: "Repository",
    text: "",
  };
  const isBroken =
    submission?.build.state === "ERROR" ||
    submission?.build.state === "CANCELLED";

  return (
    <Card>
      <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0 grow basis-72">
          <h3 className="text-base font-medium">{title}</h3>
          <p className="text-sm text-fg-muted">{text}</p>
          <p className="mt-1.5 flex flex-wrap items-center gap-x-4 gap-y-1 text-sm">
            {repository.headCommit && (
              <span className="text-fg-muted">
                Newest commit{" "}
                <code className="font-mono" title={repository.headCommit}>
                  {shortSha(repository.headCommit)}
                </code>
              </span>
            )}
            {submission && <BuildState _build={submission.build} />}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {submission && (
            <Button color="inherit" onClick={() => setShowsResult(true)}>
              Results and log
            </Button>
          )}
          {isBroken && (
            <Button
              variant="outlined"
              color="inherit"
              loading={build.isRequesting}
              onClick={build.requestBuild}
            >
              Build again
            </Button>
          )}
          {ideAvailable && (
            <OpenIdeButton repositoryId={repository.id} onError={setIdeError} />
          )}
          <Button
            variant="outlined"
            color="inherit"
            startIcon={<AccountTreeOutlined />}
            aria-expanded={showsClone}
            onClick={() => setShowsClone(!showsClone)}
          >
            Clone
          </Button>
        </div>
      </div>
      {(ideError || build.error) && (
        <Alert severity="error" sx={{ mt: 1.5 }}>
          {ideError ?? build.error}
        </Alert>
      )}
      {showsClone && (
        <div className="mt-3">
          <GitAccessPanel
            assessmentId={assessmentId}
            repositoryId={repository.id}
            cloneUrl={repository.cloneUrl}
            ideAvailable={ideAvailable}
          />
        </div>
      )}
      {submission && (
        <AppDialog
          open={showsResult}
          size="md"
          title={`Build of the ${title.toLowerCase()}`}
          onClose={() => setShowsResult(false)}
        >
          <SubmissionDetails
            submissionId={submission.id}
            version={submission.build.state}
            totalCredits={totalCredits}
            forStaff
            isStaffCode
          />
        </AppDialog>
      )}
    </Card>
  );
}
