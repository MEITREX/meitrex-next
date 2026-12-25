import type { GradeSolutionFormConfirmMutation } from "@/__generated__/GradeSolutionFormConfirmMutation.graphql";
import type { GradeSolutionFormEvaluateMutation } from "@/__generated__/GradeSolutionFormEvaluateMutation.graphql";
import type { GradeSolutionFormMutation } from "@/__generated__/GradeSolutionFormMutation.graphql";
import { toRequestError, useRequest } from "@/src/request";
import { useUnsavedGuard } from "@/components/assignment/shared/useUnsavedGuard";
import ContentViewer from "@/components/forum/richTextEditor/ContentViewer";
import TextEditor from "@/components/forum/richTextEditor/TextEditor";
import { usePublicSettings } from "@/src/publicSettings";
import { pointsOf } from "@/components/submissions/model";
import { LoadingState } from "@/components/ui/LoadingState";
import { Alert, Button, TextField } from "@mui/material";
import { Suspense, useEffect, useState } from "react";
import toast from "react-hot-toast";
import { graphql } from "react-relay";
import { AttemptChip } from "../AttemptChip";
import { stateOf } from "../model";
import type { UmlExercise } from "./LecturerUmlPage";
import type { StudentWork } from "./SolutionsTab";

/** Points and comment by hand. They replace what the evaluation gave. */
export function GradeSolutionForm({
  courseId,
  assessmentId,
  studentId,
  exercise,
  solution,
  isLatest,
  onHasChanges,
}: {
  courseId: string;
  assessmentId: string;
  studentId: string;
  exercise: UmlExercise;
  solution: StudentWork["solutions"][number];
  /** Only the last submitted attempt can be evaluated again. */
  isLatest: boolean;
  onHasChanges: (hasChanges: boolean) => void;
}) {
  const { feedback } = solution;
  const { totalPoints } = exercise;
  const { isOn } = usePublicSettings(courseId);
  const [text, setText] = useState(feedback ? String(feedback.points) : "");
  const [comment, setComment] = useState(feedback?.comment ?? "");
  const [hasChanges, setHasChanges] = useState(false);
  const [error, setError] = useState<string>();

  const [grade, isSaving] = useRequest<GradeSolutionFormMutation>(graphql`
    mutation GradeSolutionFormMutation(
      $assessmentId: UUID!
      $solutionId: UUID!
      $points: Int!
      $comment: String!
    ) {
      mutateUmlExercise(assessmentId: $assessmentId) {
        gradeSolution(
          solutionId: $solutionId
          points: $points
          comment: $comment
        ) {
          id
          evaluationStatus
          feedback {
            id
            points
            comment
            gradedByTutor
            provisional
            modelDifferences
            withheldComment
            withheldReason
          }
        }
      }
    }
  `);
  const [confirm, isConfirming] = useRequest<GradeSolutionFormConfirmMutation>(
    graphql`
      mutation GradeSolutionFormConfirmMutation(
        $assessmentId: UUID!
        $solutionId: UUID!
        $feedbackId: UUID!
      ) {
        mutateUmlExercise(assessmentId: $assessmentId) {
          confirmEvaluation(solutionId: $solutionId, feedbackId: $feedbackId) {
            id
            evaluationStatus
            feedback {
              id
              points
              comment
              gradedByTutor
              provisional
              modelDifferences
              withheldComment
              withheldReason
            }
          }
        }
      }
    `,
  );
  const [evaluate, isRequesting] =
    useRequest<GradeSolutionFormEvaluateMutation>(graphql`
      mutation GradeSolutionFormEvaluateMutation(
        $assessmentId: UUID!
        $studentId: UUID!
      ) {
        mutateUmlExercise(assessmentId: $assessmentId) {
          evaluateLatestSolution(studentId: $studentId) {
            id
            evaluationStatus
          }
        }
      }
    `);

  useEffect(() => onHasChanges(hasChanges), [hasChanges, onHasChanges]);
  useUnsavedGuard(hasChanges, "The grading is not saved.");

  const points = pointsOf(text, totalPoints);
  const isInvalid = text.trim() !== "" && points === undefined;
  const state = stateOf(solution);

  async function save() {
    if (points === undefined) return;
    setError(undefined);
    try {
      await grade({ assessmentId, solutionId: solution.id, points, comment });
      setHasChanges(false);
      toast.success("Grading saved");
    } catch (cause) {
      setError(toRequestError(cause).message);
    }
  }

  async function confirmPoints(feedbackId: string) {
    setError(undefined);
    try {
      await confirm({ assessmentId, solutionId: solution.id, feedbackId });
      toast.success("Points confirmed");
    } catch (cause) {
      setError(toRequestError(cause).message);
    }
  }

  async function evaluateAgain() {
    try {
      await evaluate({ assessmentId, studentId });
      toast.success("The diagram is being evaluated");
    } catch (cause) {
      toast.error(toRequestError(cause).message);
    }
  }

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void save();
      }}
      className="flex flex-col gap-4"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-base font-medium">Grading</h3>
        <AttemptChip attempt={solution} scoring={exercise} />
      </div>
      {feedback && (
        <p className="text-sm text-fg-muted">
          {feedback.gradedByTutor
            ? "Graded by a tutor."
            : "Graded by AI, not checked. Confirm the points, or correct and save them."}
          {feedback.provisional &&
            " The points are provisional and don't count until then."}
        </p>
      )}

      {feedback?.modelDifferences && (
        <Alert severity="warning">
          <p className="font-medium">
            The diagram may have been manipulated. What the browser of the
            student sent differs from the code:
          </p>
          <p className="mt-1 whitespace-pre-wrap wrap-anywhere">
            {feedback.modelDifferences}
          </p>
        </Alert>
      )}

      {feedback?.withheldComment && (
        <Alert severity="info">
          <p className="font-medium">
            The student did not get the feedback of the AI.{" "}
            {feedback.withheldReason}
          </p>
          <div className="mt-1 wrap-anywhere">
            <ContentViewer htmlContent={feedback.withheldComment} />
          </div>
        </Alert>
      )}

      <TextField
        label="Points"
        required
        value={text}
        onChange={({ target }) => {
          setText(target.value);
          setHasChanges(true);
        }}
        error={isInvalid}
        helperText={
          isInvalid
            ? `Whole points from 0 to ${totalPoints}`
            : `Up to ${totalPoints}`
        }
        autoComplete="off"
        fullWidth
        slotProps={{ htmlInput: { inputMode: "numeric" } }}
      />
      <div>
        <h4 className="mb-1 text-sm font-medium">Comment for the student</h4>
        <Suspense fallback={<LoadingState label="Loading editor" />}>
          <TextEditor
            initialContent={feedback?.comment}
            onContentChange={(html) => {
              setComment(html);
              setHasChanges(true);
            }}
          />
        </Suspense>
      </div>

      {error && <Alert severity="error">{error}</Alert>}
      <div className="flex flex-wrap gap-2">
        <Button
          type="submit"
          variant="contained"
          loading={isSaving}
          disabled={points === undefined || isConfirming}
        >
          Save grading
        </Button>
        {feedback && !feedback.gradedByTutor && !hasChanges && (
          <Button
            variant="outlined"
            loading={isConfirming}
            disabled={isSaving || isRequesting}
            onClick={() => confirmPoints(feedback.id)}
          >
            Confirm points
          </Button>
        )}
        {isLatest &&
          isOn("ai.enabled") &&
          !feedback?.gradedByTutor &&
          state !== "evaluating" && (
            <Button
              variant="outlined"
              loading={isRequesting}
              disabled={isSaving || isConfirming}
              onClick={evaluateAgain}
            >
              {feedback || state === "failed"
                ? "Evaluate again"
                : "Evaluate automatically"}
            </Button>
          )}
      </div>
    </form>
  );
}
