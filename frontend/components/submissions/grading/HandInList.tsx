import type {
  HandInListFragment$data,
  HandInListFragment$key,
} from "@/__generated__/HandInListFragment.graphql";
import {
  formatDateTime,
  personName,
  plural,
} from "@/components/assignment/shared/format";
import { StatusChip } from "@/components/assignment/shared/StatusChip";
import { EmptyState } from "@/components/ui/EmptyState";
import { ChevronRight } from "@mui/icons-material";
import { useMemo, useState } from "react";
import { graphql, useFragment } from "react-relay";
import { byNumber, hasScores, maxPoints } from "../model";
import { GradingDialog } from "./GradingDialog";
import { type HandInFilterState, matchesSearch } from "./HandInFilter";

export type HandIn = Omit<
  HandInListFragment$data["solutions"][number],
  "id"
> & {
  id: string;
  name: string;
};

/** What students handed in for one exercise, and how it is graded. */
export function HandInList({
  courseId,
  assessmentId,
  exerciseName,
  exercise,
  filter: { search, onlyUngraded },
}: {
  courseId: string;
  assessmentId: string;
  exerciseName: string;
  exercise: HandInListFragment$key;
  filter: HandInFilterState;
}) {
  const { solutions, tasks: unsortedTasks } = useFragment(
    graphql`
      fragment HandInListFragment on SubmissionExercise {
        tasks {
          itemId
          name
          number
          maxScore
        }
        solutions {
          id
          submissionDate
          userName
          firstName
          lastName
          files {
            id
            name
            downloadUrl
          }
          result {
            status
            results {
              itemId
              score
            }
          }
        }
      }
    `,
    exercise,
  );
  /** Order fixed on opening, so that a graded hand-in stays in place. */
  const [opened, setOpened] = useState<{ ids: string[]; current: string }>();

  const tasks = useMemo(() => byNumber(unsortedTasks), [unsortedTasks]);
  const handIns = useMemo(
    () =>
      solutions
        .flatMap((solution): HandIn[] =>
          solution.id
            ? [{ ...solution, id: solution.id, name: personName(solution) }]
            : [],
        )
        .sort((a, b) => a.name.localeCompare(b.name)),
    [solutions],
  );
  const visible = handIns.filter(
    ({ name, userName, result }) =>
      (!onlyUngraded || result.status === "pending") &&
      matchesSearch(search, `${name} ${userName} ${exerciseName}`),
  );

  const current =
    opened && handIns.find((handIn) => handIn.id === opened.current);
  const openedHandIns = opened?.ids.flatMap(
    (id) => handIns.find((handIn) => handIn.id === id) ?? [],
  );

  return (
    <>
      {handIns.length === 0 ? (
        <EmptyState title="Nothing handed in yet">
          Files of students appear here.
        </EmptyState>
      ) : visible.length === 0 ? (
        <EmptyState title="No hand-in matches">
          Change the search or switch the filter off.
        </EmptyState>
      ) : (
        <ul className="flex flex-col gap-2">
          {visible.map((handIn) => (
            <li key={handIn.id}>
              <button
                type="button"
                onClick={() =>
                  setOpened({
                    ids: visible.map(({ id }) => id),
                    current: handIn.id,
                  })
                }
                className="flex min-h-tap w-full items-center gap-3 rounded-box border border-line-strong bg-surface py-2 pr-2 pl-4 text-left hover:bg-surface-hover"
              >
                <span className="flex min-w-0 grow flex-wrap items-center gap-x-4 gap-y-1">
                  <span className="min-w-0 grow basis-52">
                    <span className="block font-medium wrap-anywhere">
                      {handIn.name}
                    </span>
                    <span className="block text-[13px] text-fg-muted">
                      {handIn.files.length > 0
                        ? plural(handIn.files.length, "file")
                        : "No files"}
                      {handIn.submissionDate &&
                        `, ${formatDateTime(handIn.submissionDate)}`}
                    </span>
                  </span>
                  <HandInStatus handIn={handIn} max={maxPoints(tasks)} />
                </span>
                <ChevronRight color="action" />
              </button>
            </li>
          ))}
        </ul>
      )}

      {current && openedHandIns && (
        <GradingDialog
          courseId={courseId}
          assessmentId={assessmentId}
          exerciseName={exerciseName}
          tasks={tasks}
          handIns={openedHandIns}
          current={current}
          onSelect={(id) => setOpened((old) => old && { ...old, current: id })}
          onClose={() => setOpened(undefined)}
        />
      )}
    </>
  );
}

function HandInStatus({ handIn, max }: { handIn: HandIn; max: number }) {
  const { status, results } = handIn.result;
  const points = results.reduce((sum, { score }) => sum + (score ?? 0), 0);
  const isDraft = status === "pending" && hasScores(handIn.result);
  const isPending = status === "pending";
  return (
    <span className="flex items-center gap-3">
      {(!isPending || isDraft) && max > 0 && (
        <span className="text-sm whitespace-nowrap text-fg-muted tabular-nums">
          {points} of {max}
        </span>
      )}
      <StatusChip
        status={
          !isPending
            ? status === "passed"
              ? "passed"
              : "failed"
            : isDraft
              ? "draft"
              : "waiting"
        }
      />
    </span>
  );
}
