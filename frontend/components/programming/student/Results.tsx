import type { ResultsFragment$key } from "@/__generated__/ResultsFragment.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { useConfirmation } from "@/src/useConfirmation";
import { useAITutorStore } from "@/stores/aiTutorStore";
import { Alert, Button, Tab, Tabs } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment } from "react-relay";
import { isOpen } from "../build/BuildState";
import { BuildUpdates } from "../build/BuildUpdates";
import { SubmissionDetails, versionOf } from "../build/SubmissionDetails";
import { SubmissionList } from "../build/SubmissionList";
import { useRequestBuild } from "../build/useRequestBuild";

type TabName = "result" | "submissions";

/** The latest result and all submissions, kept up to date. */
export function Results({
  _exercise,
  name,
  hasTutor,
  onChange,
}: {
  _exercise: ResultsFragment$key;
  /** Name of the exercise, for questions to the tutor. */
  name: string;
  hasTutor: boolean;
  onChange: () => Promise<void>;
}) {
  const exercise = useFragment(
    graphql`
      fragment ResultsFragment on ProgrammingExercise {
        totalCredits
        policy {
          kind
        }
        myParticipation {
          id
          repository {
            id
          }
          counted {
            id
          }
          submissions(first: 100) {
            id
            build {
              submissionId
              state
            }
            result {
              credits
              maxCredits
              unreleasedTests
            }
            ...SubmissionListFragment
          }
        }
      }
    `,
    _exercise,
  );
  const participation = exercise.myParticipation!;
  const { submissions, counted } = participation;
  const [tab, setTab] = useState<TabName>("result");
  const confirm = useConfirmation();
  const build = useRequestBuild(participation.repository.id, onChange);

  const openChat = useAITutorStore((state) => state.openChat);
  const setDraft = useAITutorStore((state) => state.setDraft);
  /** Opens the tutor with a question that the student can still change. */
  function askTutor(test: string) {
    setDraft(
      `Why could the test “${test}” of the exercise “${name}” fail with my code?`,
    );
    openChat();
  }

  // While the newest one is built, the result before it stays on the page.
  const shown =
    submissions.find((submission) => submission.result) ?? submissions[0];

  async function buildFirst() {
    const isSure =
      exercise.policy.kind === "NONE" ||
      (await confirm({
        title: "Build the repository now",
        confirmText: "Build",
        message:
          "This builds what is in your repository now, and it counts as a hand-in.",
      }));
    if (isSure) build.requestBuild();
  }

  return (
    <section
      id="results"
      aria-label="Results"
      className="flex scroll-mt-4 flex-col gap-4"
    >
      <BuildUpdates
        participationId={participation.id}
        openSubmissionIds={submissions
          .filter(({ build }) => isOpen(build.state))
          .map(({ id }) => id)}
        onChange={onChange}
      />
      <Tabs
        value={tab}
        onChange={(_, value: TabName) => setTab(value)}
        aria-label="Results"
        variant="scrollable"
        sx={{ borderBottom: "1px solid var(--mx-line-strong)" }}
      >
        <Tab
          value="result"
          label="Latest result"
          id="results-tab-result"
          aria-controls="results-panel"
        />
        <Tab
          value="submissions"
          label={`Hand-ins (${submissions.length})`}
          id="results-tab-submissions"
          aria-controls="results-panel"
        />
      </Tabs>
      <div
        role="tabpanel"
        id="results-panel"
        aria-labelledby={`results-tab-${tab}`}
      >
        {!shown ? (
          <EmptyState
            title="No hand-ins yet"
            action={
              <Button
                variant="outlined"
                loading={build.isRequesting}
                onClick={buildFirst}
              >
                I have pushed already
              </Button>
            }
          >
            Push to your repository, and the result appears here.
          </EmptyState>
        ) : tab === "result" ? (
          <SubmissionDetails
            key={shown.id}
            submissionId={shown.id}
            version={versionOf(shown)}
            totalCredits={exercise.totalCredits}
            isCounted={shown.id === counted?.id}
            onAskTutor={hasTutor ? askTutor : undefined}
          />
        ) : (
          <div className="flex flex-col items-start gap-2">
            <SubmissionList
              _submissions={submissions}
              countedId={counted?.id}
              totalCredits={exercise.totalCredits}
            />
            <Button
              color="inherit"
              loading={build.isRequesting}
              onClick={build.requestBuild}
            >
              My last push is missing
            </Button>
          </div>
        )}
      </div>
      {build.error && <Alert severity="error">{build.error}</Alert>}
    </section>
  );
}
