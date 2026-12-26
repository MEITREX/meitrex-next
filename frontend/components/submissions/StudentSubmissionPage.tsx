import type { StudentSubmissionPageQuery } from "@/__generated__/StudentSubmissionPageQuery.graphql";
import { formatDateTime, plural } from "@/components/assignment/shared/format";
import { StatusChip } from "@/components/assignment/shared/StatusChip";
import { PageError } from "@/components/PageError";
import { Card } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { LockOutlined } from "@mui/icons-material";
import { useReopened } from "@/src/navigation";
import { Alert } from "@mui/material";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import { FileList } from "./files/FileList";
import { UploadArea } from "./files/UploadArea";
import { useDeleteFile } from "./files/useDeleteFile";
import { useSolutionFiles } from "./files/useFileTargets";
import { useUploadRules } from "./files/useUploadRules";
import {
  byNumber,
  maxPoints,
  type SubmissionResult,
  type SubmissionTask,
} from "./model";
import { useIsOver } from "@/components/assignment/shared/useIsOver";

const query = graphql`
  query StudentSubmissionPageQuery($assessmentId: UUID!) {
    contentsByIds(ids: [$assessmentId]) {
      id
      metadata {
        name
      }
      isAvailableToBeWorkedOn
    }
    submissionExerciseByUser(assessmentId: $assessmentId) {
      endDate
      files {
        id
        name
        downloadUrl
      }
      tasks {
        itemId
        name
        maxScore
        number
      }
      solutions {
        id
        submissionDate
        files {
          id
          name
          downloadUrl
        }
        result {
          results {
            itemId
            score
          }
          status
        }
      }
    }
  }
`;

/** Where students read an exercise, hand in files, and see their result. */
export function StudentSubmissionPage({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const environment = useRelayEnvironment();
  const { contentsByIds, submissionExerciseByUser: exercise } =
    useLazyLoadQuery<StudentSubmissionPageQuery>(
      query,
      { assessmentId },
      { fetchPolicy: "network-only" },
    );
  const rules = useUploadRules(courseId, "submission");
  const isOver = useIsOver(exercise.endDate);

  const solution = exercise.solutions.at(-1);
  const target = useSolutionFiles(
    courseId,
    assessmentId,
    solution?.id ?? undefined,
  );

  async function reload() {
    await fetchQuery<StudentSubmissionPageQuery>(environment, query, {
      assessmentId,
    }).toPromise();
  }
  // what is shown stays if this fails
  useReopened(() => void reload().catch(() => {}));
  const deleteFile = useDeleteFile(target, reload);

  const content = contentsByIds[0];
  if (!content) return <PageError message="This exercise does not exist." />;

  const tasks = byNumber(exercise.tasks);
  const files = solution?.files ?? [];
  const isPublished = !!solution && solution.result.status !== "pending";

  const header = (
    <PageHeader
      title={content.metadata.name}
      subtitle={`${isOver ? "Was due" : "Due"} ${formatDateTime(exercise.endDate)}`}
      back={{ href: `/courses/${courseId}`, label: "Course" }}
    />
  );

  // a result can be read even if the exercise was locked again
  if (!content.isAvailableToBeWorkedOn && !isPublished) {
    return (
      <main>
        {header}
        <EmptyState title="Still locked" icon={<LockOutlined />}>
          Finish the contents before this one, or wait until its chapter starts.
        </EmptyState>
      </main>
    );
  }

  return (
    <main>
      {header}
      <div className="flex flex-col gap-6">
        {isPublished && <Result result={solution.result} tasks={tasks} />}

        {tasks.length > 0 && !isPublished && (
          <section>
            <h2 className="mb-3 text-[19px]/6 font-medium">Tasks</h2>
            <Card>
              <ul className="flex flex-col gap-2">
                {tasks.map(({ itemId, number, name, maxScore }) => (
                  <li key={itemId} className="flex justify-between gap-4">
                    <span className="min-w-0 wrap-anywhere">
                      {number}. {name}
                    </span>
                    <span className="whitespace-nowrap text-fg-muted">
                      {plural(maxScore, "point")}
                    </span>
                  </li>
                ))}
              </ul>
            </Card>
          </section>
        )}

        <section>
          <h2 className="mb-3 text-[19px]/6 font-medium">Files to work with</h2>
          {exercise.files.length > 0 ? (
            <FileList files={exercise.files} />
          ) : (
            <p className="text-fg-muted">There are none for this submission.</p>
          )}
        </section>

        <section>
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-[19px]/6 font-medium">Your hand-in</h2>
            {files.length > 0 && !isPublished && (
              <StatusChip status="waiting">Handed in, not graded</StatusChip>
            )}
          </div>
          <div className="flex flex-col gap-3">
            {files.length > 0 ? (
              <>
                <FileList
                  files={files}
                  onDelete={isOver || isPublished ? undefined : deleteFile}
                />
                {solution?.submissionDate && (
                  <p className="text-sm text-fg-muted">
                    Last changed {formatDateTime(solution.submissionDate)}
                  </p>
                )}
              </>
            ) : (
              <p className="text-fg-muted">You have not handed in anything.</p>
            )}
            {isPublished ? (
              <Alert severity="info">
                Your hand-in has been graded, so its files can&apos;t be changed
                any more. Ask your tutor if you need to change something.
              </Alert>
            ) : isOver ? (
              <Alert severity="info">
                The due date has passed, so nothing can be changed.
              </Alert>
            ) : (
              <>
                <UploadArea
                  target={target}
                  rules={rules}
                  label="Choose files to hand in"
                  onUploaded={reload}
                />
                <p className="text-sm text-fg-muted">
                  A file counts as handed in as soon as it is in the list. You
                  can change your files until the due date, or until your
                  hand-in is graded.
                </p>
              </>
            )}
          </div>
        </section>
      </div>
    </main>
  );
}

function Result({
  result: { status, results },
  tasks,
}: {
  result: SubmissionResult;
  tasks: readonly SubmissionTask[];
}) {
  const scoreOf = (itemId: string) =>
    results.find((result) => result.itemId === itemId)?.score ?? 0;
  const total = tasks.reduce((sum, { itemId }) => sum + scoreOf(itemId), 0);

  return (
    <Card muted as="section">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-[19px]/6 font-medium">
          {tasks.length > 0
            ? `${total} of ${plural(maxPoints(tasks), "point")}`
            : "Your result"}
        </h2>
        <StatusChip status={status === "passed" ? "passed" : "failed"} />
      </div>
      {tasks.length > 0 && (
        <ul className="mt-3 flex flex-col gap-2">
          {tasks.map(({ itemId, number, name, maxScore }) => (
            <li
              key={itemId}
              className="flex justify-between gap-4 border-t border-line pt-2"
            >
              <span className="min-w-0 wrap-anywhere">
                {number}. {name}
              </span>
              <span className="whitespace-nowrap tabular-nums">
                {scoreOf(itemId)} of {maxScore}
              </span>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}
