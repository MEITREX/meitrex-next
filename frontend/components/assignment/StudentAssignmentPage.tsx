import type { StudentAssignmentPageQuery } from "@/__generated__/StudentAssignmentPageQuery.graphql";
import { PageError } from "@/components/PageError";
import { Card } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { HourglassEmptyOutlined, LockOutlined } from "@mui/icons-material";
import { LinearProgress } from "@mui/material";
import {
  fetchQuery,
  graphql,
  useLazyLoadQuery,
  useRelayEnvironment,
} from "react-relay";
import { useReopened } from "@/src/navigation";
import { AssignmentDescription, assignmentSubtitle } from "./AssignmentInfo";
import {
  exerciseLabel,
  formatCredits,
  requiredCredits,
  subexerciseLabel,
} from "./grading/model";
import { formatDate } from "./shared/format";
import { StatusChip } from "./shared/StatusChip";

const query = graphql`
  query StudentAssignmentPageQuery($id: UUID!) {
    currentUserInfo {
      id
    }
    contentsByIds(ids: [$id]) {
      id
      metadata {
        name
      }
      ... on AssignmentAssessment {
        assignment {
          assignmentType
          date
          description
          totalCredits
          requiredPercentage
          exercises {
            itemId
            number
            totalExerciseCredits
            tutorFeedback
            subexercises {
              itemId
              number
              totalSubexerciseCredits
              tutorFeedback
            }
          }
        }
      }
    }
    getGradingsForAssignment(assessmentId: $id) {
      studentId
      date
      achievedCredits
      exerciseGradings {
        itemId
        achievedCredits
        subexerciseGradings {
          itemId
          achievedCredits
        }
      }
    }
  }
`;

/** What a student sees of an exercise sheet or test: the own credits. */
export function StudentAssignmentPage({
  courseId,
  assessmentId,
}: {
  courseId: string;
  assessmentId: string;
}) {
  const environment = useRelayEnvironment();
  const {
    contentsByIds,
    getGradingsForAssignment: gradings,
    currentUserInfo,
  } = useLazyLoadQuery<StudentAssignmentPageQuery>(
    query,
    { id: assessmentId },
    { fetchPolicy: "network-only" },
  );
  useReopened(() => {
    fetchQuery<StudentAssignmentPageQuery>(environment, query, {
      id: assessmentId,
    }).subscribe({});
  });

  const content = contentsByIds[0];
  const assignment = content?.assignment;
  if (!assignment) {
    return <PageError message="This content is not available." />;
  }

  // tutors who look at the page as a student get the gradings of everybody
  const grading = gradings.find(
    ({ studentId }) => studentId === currentUserInfo.id,
  );
  const achieved = grading?.achievedCredits;
  const total = assignment.totalCredits ?? 0;
  const required = requiredCredits(assignment);

  return (
    <main>
      <PageHeader
        title={content.metadata.name}
        subtitle={assignmentSubtitle(assignment)}
        back={{ href: `/courses/${courseId}`, label: "Course" }}
      />
      <AssignmentDescription text={assignment.description} />

      {grading && achieved != null ? (
        <>
          <Card muted>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-[19px]/6 font-medium">
                {formatCredits(achieved)} of {formatCredits(total)} points
              </h2>
              <StatusChip
                status={achieved + 1e-6 >= required ? "passed" : "failed"}
              />
            </div>
            <LinearProgress
              variant="determinate"
              aria-label="Achieved points"
              value={total > 0 ? Math.min(100, (achieved / total) * 100) : 100}
              sx={{ my: 1.5 }}
            />
            <p className="text-sm text-fg-muted">
              {formatCredits(required)} points are needed to pass.
              {grading.date && ` Graded on ${formatDate(grading.date)}.`}
            </p>
          </Card>

          {!!assignment.exercises?.length && (
            <section className="mt-6">
              <h2 className="mb-3 text-[19px]/6 font-medium">Exercises</h2>
              <ul className="flex flex-col gap-2">
                {assignment.exercises.map((exercise, index) => {
                  const label = exerciseLabel(exercise, index);
                  const result = grading.exerciseGradings?.find(
                    ({ itemId }) => itemId === exercise.itemId,
                  );
                  return (
                    <Card as="li" key={exercise.itemId}>
                      <CreditsLine
                        label={`Exercise ${label}`}
                        achieved={result?.achievedCredits}
                        max={exercise.totalExerciseCredits}
                        feedback={exercise.tutorFeedback}
                        isMain
                      />
                      {exercise.subexercises.map((part, partIndex) => (
                        <CreditsLine
                          key={part.itemId}
                          label={subexerciseLabel(label, part, partIndex)}
                          achieved={
                            result?.subexerciseGradings.find(
                              (sub) => sub?.itemId === part.itemId,
                            )?.achievedCredits
                          }
                          max={part.totalSubexerciseCredits}
                          feedback={part.tutorFeedback}
                        />
                      ))}
                    </Card>
                  );
                })}
              </ul>
            </section>
          )}
        </>
      ) : assignment.totalCredits == null ? (
        <EmptyState title="Still locked" icon={<LockOutlined />}>
          Finish the contents before it, or wait until its chapter starts.
        </EmptyState>
      ) : (
        <EmptyState title="Not graded yet" icon={<HourglassEmptyOutlined />}>
          Your points appear here once everything is graded. You can get up to{" "}
          {formatCredits(total)}; {formatCredits(required)} are needed to pass.
        </EmptyState>
      )}
    </main>
  );
}

function CreditsLine({
  label,
  achieved,
  max,
  feedback,
  isMain = false,
}: {
  label: string;
  achieved: number | undefined;
  max: number;
  feedback?: string | null;
  isMain?: boolean;
}) {
  return (
    <div
      className={
        isMain ? "font-medium" : "mt-2 border-t border-line pt-2 text-fg-muted"
      }
    >
      <div className="flex justify-between gap-4">
        <span className="min-w-0 wrap-anywhere">{label}</span>
        <span className="whitespace-nowrap tabular-nums">
          {achieved === undefined ? "–" : formatCredits(achieved)} of{" "}
          {formatCredits(max)}
        </span>
      </div>
      {feedback && (
        <p className="mt-1 text-sm font-normal whitespace-pre-line text-fg-muted wrap-anywhere">
          {feedback}
        </p>
      )}
    </div>
  );
}
