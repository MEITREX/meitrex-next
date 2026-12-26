import type { WorkFragment$key } from "@/__generated__/WorkFragment.graphql";
import { AccountTreeOutlined } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { useEffect, useRef, useState } from "react";
import { graphql, useFragment } from "react-relay";
import { BuildState, explain } from "../build/BuildState";
import { pointsText } from "../build/points";
import { useRequestBuild } from "../build/useRequestBuild";
import { GitAccessPanel } from "../GitAccessPanel";
import { OpenIdeButton } from "../OpenIdeButton";

/** The ways to the code, and in one line how the newest submission is doing. */
export function Work({
  _exercise,
  takesFocus,
  onChange,
}: {
  _exercise: WorkFragment$key;
  /** The button that had the focus was replaced by this. */
  takesFocus: boolean;
  onChange: () => Promise<void>;
}) {
  const exercise = useFragment(
    graphql`
      fragment WorkFragment on ProgrammingExercise {
        assessmentId
        totalCredits
        localClone
        ideAvailable
        myParticipation {
          id
          canPush
          pushBlockedReason
          repository {
            id
            cloneUrl
          }
          counted {
            id
            result {
              buildFailed
              credits
              maxCredits
            }
          }
          submissions(first: 100) {
            id
            build {
              submissionId
              state
              ...BuildStateFragment
            }
          }
        }
      }
    `,
    _exercise,
  );
  const participation = exercise.myParticipation!;
  const { repository, counted } = participation;
  const newest = participation.submissions[0];

  const [ideError, setIdeError] = useState<string | null>(null);
  const [showsClone, setShowsClone] = useState(false);
  const build = useRequestBuild(repository.id, onChange);

  const buttons = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (takesFocus) buttons.current?.querySelector("button")?.focus();
  }, [takesFocus]);

  return (
    <div className="flex flex-col gap-3">
      <div ref={buttons} className="flex flex-wrap gap-2">
        {exercise.ideAvailable && (
          <OpenIdeButton
            isMain
            repositoryId={repository.id}
            onError={setIdeError}
          />
        )}
        {exercise.localClone && (
          <Button
            variant="outlined"
            color="inherit"
            startIcon={<AccountTreeOutlined />}
            aria-expanded={showsClone}
            onClick={() => setShowsClone(!showsClone)}
          >
            Clone repository
          </Button>
        )}
      </div>
      <p className="text-sm text-fg-muted wide:hidden">
        To write code, open this page on a computer.
      </p>
      {ideError && (
        <Alert severity="error" onClose={() => setIdeError(null)}>
          {ideError}
        </Alert>
      )}
      {showsClone && exercise.localClone && (
        <GitAccessPanel
          assessmentId={exercise.assessmentId}
          repositoryId={repository.id}
          cloneUrl={repository.cloneUrl}
          ideAvailable={exercise.ideAvailable}
        />
      )}
      {!participation.canPush && (
        <Alert severity="warning">
          You can&apos;t submit any more. {participation.pushBlockedReason}
        </Alert>
      )}

      {newest && (
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 rounded-box bg-surface-muted px-4 py-2">
          <span role="status">
            <BuildState _build={newest.build} />
          </span>
          {counted?.result && (
            <span className="font-medium">
              {pointsText(counted.result, exercise.totalCredits)}
            </span>
          )}
          <a
            href="#results"
            className="ml-auto flex min-h-tap items-center text-primary hover:underline"
          >
            Show results
          </a>
          {newest.build.state === "ERROR" && (
            <Button
              variant="outlined"
              loading={build.isRequesting}
              onClick={build.requestBuild}
            >
              Build again
            </Button>
          )}
          {newest.build.state === "ERROR" && (
            <p className="basis-full pb-1 text-sm">
              {explain(newest.build.state, false)}
            </p>
          )}
        </div>
      )}
      {build.error && <Alert severity="error">{build.error}</Alert>}
    </div>
  );
}
