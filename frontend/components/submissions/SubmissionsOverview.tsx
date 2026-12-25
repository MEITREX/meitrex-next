import type { SubmissionsOverviewExerciseQuery } from "@/__generated__/SubmissionsOverviewExerciseQuery.graphql";
import type { SubmissionsOverviewQuery } from "@/__generated__/SubmissionsOverviewQuery.graphql";
import { formatDateTime, plural } from "@/components/assignment/shared/format";
import { toRequestError } from "@/src/request";
import { StaffOnly } from "@/components/courses/shared/StaffOnly";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorState } from "@/components/ui/ErrorState";
import { LoadingState } from "@/components/ui/LoadingState";
import { MenuItem, TextField } from "@mui/material";
import { Link } from "@/src/navigation";
import { Suspense, useState } from "react";
import { ErrorBoundary } from "react-error-boundary";
import { graphql, useLazyLoadQuery } from "react-relay";
import {
  HandInFilter,
  type HandInFilterState,
  useHandInFilter,
} from "./grading/HandInFilter";
import { HandInList } from "./grading/HandInList";
import { useIsOver } from "@/components/assignment/shared/useIsOver";

const ALL = "all";

/** The hand-ins of all exercises of a course. */
export function SubmissionsOverview({ courseId }: { courseId: string }) {
  return (
    <StaffOnly
      courseId={courseId}
      title="Submissions"
      noAccess="You find what you handed in yourself in the submission on the course page."
    >
      <Exercises courseId={courseId} />
    </StaffOnly>
  );
}

function Exercises({ courseId }: { courseId: string }) {
  const { coursesByIds } = useLazyLoadQuery<SubmissionsOverviewQuery>(
    graphql`
      query SubmissionsOverviewQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          chapters {
            elements {
              id
              contents {
                id
                __typename
                metadata {
                  name
                }
              }
            }
          }
        }
      }
    `,
    { courseId },
    { fetchPolicy: "store-and-network" },
  );
  const filter = useHandInFilter();
  const [selectedId, setSelectedId] = useState(ALL);

  const exercises = (coursesByIds[0]?.chapters.elements ?? [])
    .flatMap(({ contents }) => contents)
    .filter(({ __typename }) => __typename === "SubmissionAssessment");
  if (exercises.length === 0) {
    return (
      <EmptyState title="No submissions">
        Add one to a chapter on the course page. What students hand in appears
        here.
      </EmptyState>
    );
  }

  const selected = exercises.filter(
    ({ id }) => selectedId === ALL || id === selectedId,
  );

  return (
    <>
      <HandInFilter filter={filter} label="Search students or exercises">
        <TextField
          select
          label="Exercise"
          size="small"
          value={selectedId}
          onChange={(event) => setSelectedId(event.target.value)}
          sx={{ width: { xs: "100%", sm: 240 } }}
        >
          <MenuItem value={ALL}>All</MenuItem>
          {exercises.map(({ id, metadata }) => (
            <MenuItem key={id} value={id}>
              {metadata.name}
            </MenuItem>
          ))}
        </TextField>
      </HandInFilter>

      <div className="flex flex-col gap-8">
        {selected.map(({ id, metadata: { name } }) => (
          <section key={id}>
            <h2 className="text-[19px]/6 font-medium wrap-anywhere">
              <Link
                href={`/courses/${courseId}/submissions/${id}`}
                className="hover:underline"
              >
                {name}
              </Link>
            </h2>
            {/* one exercise that can't be loaded must not hide the others */}
            <ErrorBoundary
              fallbackRender={({ error, resetErrorBoundary }) => (
                <ErrorState
                  message={toRequestError(error).message}
                  onRetry={resetErrorBoundary}
                />
              )}
            >
              <Suspense fallback={<LoadingState label="Loading hand-ins" />}>
                <Exercise
                  courseId={courseId}
                  assessmentId={id}
                  name={name}
                  filter={filter}
                />
              </Suspense>
            </ErrorBoundary>
          </section>
        ))}
      </div>
    </>
  );
}

function Exercise({
  courseId,
  assessmentId,
  name,
  filter,
}: {
  courseId: string;
  assessmentId: string;
  name: string;
  filter: HandInFilterState;
}) {
  const { submissionExerciseForLecturer: exercise } =
    useLazyLoadQuery<SubmissionsOverviewExerciseQuery>(
      graphql`
        query SubmissionsOverviewExerciseQuery($assessmentId: UUID!) {
          submissionExerciseForLecturer(assessmentId: $assessmentId) {
            endDate
            tasks {
              itemId
            }
            solutions {
              id
            }
            ...HandInListFragment
          }
        }
      `,
      { assessmentId },
      { fetchPolicy: "store-and-network" },
    );
  const isOver = useIsOver(exercise.endDate);

  return (
    <>
      <p className="mb-3 text-sm text-fg-muted">
        {isOver ? "Closed since" : "Open until"}{" "}
        {formatDateTime(exercise.endDate)},{" "}
        {plural(exercise.solutions.length, "hand-in")},{" "}
        {plural(exercise.tasks.length, "task")}
      </p>
      <HandInList
        courseId={courseId}
        assessmentId={assessmentId}
        exerciseName={name}
        exercise={exercise}
        filter={filter}
      />
    </>
  );
}
