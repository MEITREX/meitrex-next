import type { StaffExerciseFragment$key } from "@/__generated__/StaffExerciseFragment.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { Tab, Tabs } from "@mui/material";
import { Suspense, useEffect, useState } from "react";
import { graphql, useFragment } from "react-relay";
import { isOpen } from "../build/BuildState";
import { BuildUpdates } from "../build/BuildUpdates";
import { Markdown } from "../Markdown";
import { useWhenPassed } from "../useDates";
import { ExerciseBuildUpdates } from "./ExerciseBuildUpdates";
import { isBuilding, releaseOf } from "./ReleaseNotice";
import { Setup } from "./Setup";
import { StudentTable } from "./StudentTable";
import { TestCaseEditor } from "./TestCaseEditor";

/** Only for events that got lost: changes arrive through a subscription. */
const POLL_MS = 60_000;

type TabName = "setup" | "tests" | "students" | "task";

/** The exercise as tutors and administrators of the course see it. */
export function StaffExercise({
  _content,
  courseId,
  isAdmin,
  onChange,
}: {
  _content: StaffExerciseFragment$key;
  courseId: string;
  /** Tutors can look at everything, but change nothing. */
  isAdmin: boolean;
  /** Loads the exercise again. */
  onChange: () => Promise<void>;
}) {
  const content = useFragment(
    graphql`
      fragment StaffExerciseFragment on AssignmentAssessment {
        id
        ...TestCaseEditorItemsFragment
        assignment {
          programmingExercise {
            problemStatement
            releaseDate
            dueDate
            ...SetupFragment
            ...TestCaseEditorFragment
            ...StudentTableFragment
            setup {
              hiddenTests
              testCases {
                id
                active
                heldBack
                visibility
              }
              templateBuild {
                id
                build {
                  submissionId
                  state
                }
              }
              solutionBuild {
                id
                build {
                  submissionId
                  state
                }
              }
              participations {
                id
                dueDate
                repository {
                  id
                }
                counted {
                  id
                  build {
                    submissionId
                    state
                  }
                  result {
                    buildFailed
                    unreleasedTests
                  }
                }
                submissions(first: 1) {
                  id
                  build {
                    submissionId
                    state
                  }
                }
              }
            }
          }
        }
      }
    `,
    _content,
  );
  const exercise = content.assignment!.programmingExercise!;
  const setup = exercise.setup!;
  const [tab, setTab] = useState<TabName>("setup");

  useWhenPassed(
    [
      exercise.releaseDate,
      exercise.dueDate,
      ...setup.participations.map(({ dueDate }) => dueDate),
    ],
    onChange,
  );
  const isChanging =
    setup.participations.some(isBuilding) ||
    !!releaseOf(setup.participations, setup, exercise.dueDate)?.isRunning;
  useEffect(() => {
    if (!isChanging) return;
    const timer = setInterval(onChange, POLL_MS);
    return () => clearInterval(timer);
  }, [isChanging, onChange]);

  const tabs: { name: TabName; label: string }[] = [
    { name: "setup", label: "Setup" },
    {
      name: "tests",
      label: `Tests (${setup.testCases.filter((test) => test.active).length})`,
    },
    { name: "students", label: `Students (${setup.participations.length})` },
    { name: "task", label: "Task" },
  ];

  return (
    <>
      <BuildUpdates
        openSubmissionIds={[setup.templateBuild, setup.solutionBuild].flatMap(
          (submission) =>
            submission && isOpen(submission.build.state) ? [submission.id] : [],
        )}
        pollMs={POLL_MS}
        onChange={onChange}
      />
      <ExerciseBuildUpdates
        assessmentId={content.id}
        participations={setup.participations}
        onChange={onChange}
      />
      <Tabs
        value={tab}
        onChange={(_, value: TabName) => setTab(value)}
        aria-label="Exercise"
        variant="scrollable"
        allowScrollButtonsMobile
        sx={{ borderBottom: "1px solid var(--mx-line-strong)", mb: 3 }}
      >
        {tabs.map(({ name, label }) => (
          <Tab
            key={name}
            value={name}
            label={label}
            id={`staff-tab-${name}`}
            aria-controls="staff-panel"
          />
        ))}
      </Tabs>
      <div
        role="tabpanel"
        id="staff-panel"
        aria-labelledby={`staff-tab-${tab}`}
      >
        <Suspense fallback={<LoadingState />}>
          {tab === "setup" && (
            <Setup _exercise={exercise} isAdmin={isAdmin} onChange={onChange} />
          )}
          {tab === "tests" && (
            <TestCaseEditor
              _exercise={exercise}
              _content={content}
              isAdmin={isAdmin}
              onSaved={onChange}
            />
          )}
          {tab === "students" && (
            <StudentTable
              _exercise={exercise}
              courseId={courseId}
              isAdmin={isAdmin}
              onChange={onChange}
            />
          )}
          {tab === "task" &&
            (exercise.problemStatement.trim() ? (
              <div className="max-w-4xl">
                <Markdown>{exercise.problemStatement}</Markdown>
              </div>
            ) : (
              <EmptyState title="The task is not described yet">
                {isAdmin && "Choose Edit to write it."}
              </EmptyState>
            ))}
        </Suspense>
      </div>
    </>
  );
}
