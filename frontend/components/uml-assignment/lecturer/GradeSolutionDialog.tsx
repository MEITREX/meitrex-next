import { formatDateTime } from "@/components/assignment/shared/format";
import { FullScreenDialog } from "@/components/assignment/shared/FullScreenDialog";
import { Diagram } from "@/components/hylimo/Diagram";
import { useConfirmation } from "@/src/useConfirmation";
import { ContentCopy, NavigateBefore, NavigateNext } from "@mui/icons-material";
import { Button, IconButton, MenuItem, TextField } from "@mui/material";
import { useState } from "react";
import toast from "react-hot-toast";
import { latestSubmitted } from "../model";
import { GradeSolutionForm } from "./GradeSolutionForm";
import type { UmlExercise } from "./LecturerUmlPage";
import type { StudentWork } from "./SolutionsTab";

/** The diagrams of one student with the grading beside them. */
export function GradeSolutionDialog({
  courseId,
  assessmentId,
  exercise,
  students,
  currentId,
  onSelect,
  onClose,
}: {
  courseId: string;
  assessmentId: string;
  exercise: UmlExercise;
  /** In the order of the list, to go to the next one. */
  students: readonly StudentWork[];
  currentId: string;
  onSelect: (studentId: string) => void;
  onClose: () => void;
}) {
  const confirm = useConfirmation();
  const [hasChanges, setHasChanges] = useState(false);
  /** Undefined for the attempt that counts. */
  const [attemptId, setAttemptId] = useState<string>();

  const index = students.findIndex(({ studentId }) => studentId === currentId);
  const student = students[index];
  if (!student) return null;

  const previous = students[index - 1];
  const next = students[index + 1];
  const latest = latestSubmitted(student.solutions);
  const solution =
    student.solutions.find(({ id }) => id === attemptId) ??
    latest ??
    student.solutions[0];

  async function leave(action: () => void) {
    const mayLeave =
      !hasChanges ||
      (await confirm({
        title: "Leave without saving?",
        message: `The grading for ${student.name} is not saved.`,
        confirmText: "Leave",
      }));
    if (!mayLeave) return;
    setHasChanges(false);
    action();
  }

  const goTo = ({ studentId }: StudentWork) =>
    leave(() => {
      setAttemptId(undefined);
      onSelect(studentId);
    });

  async function copyId() {
    try {
      await navigator.clipboard.writeText(currentId);
      toast.success("Id copied");
    } catch {
      toast.error(`The id could not be copied. It is ${currentId}`);
    }
  }

  return (
    <FullScreenDialog
      title={student.name}
      subtitle={`${index + 1} of ${students.length}`}
      onClose={() => leave(onClose)}
      actions={
        <>
          <IconButton
            aria-label="Previous student"
            disabled={!previous}
            onClick={() => goTo(previous)}
          >
            <NavigateBefore />
          </IconButton>
          <IconButton
            aria-label="Next student"
            disabled={!next}
            onClick={() => goTo(next)}
          >
            <NavigateNext />
          </IconButton>
        </>
      }
    >
      <div className="flex h-full flex-col max-wide:overflow-y-auto wide:grid wide:grid-cols-[minmax(0,1fr)_380px] wide:grid-rows-[minmax(0,1fr)]">
        <div className="min-w-0 flex-none p-4 wide:overflow-y-auto">
          <Diagram
            title="Diagram"
            value={solution.diagram.diagramCode}
            readOnly
            className="h-[calc(100dvh-160px)] min-h-90"
          />
        </div>
        <div className="flex flex-none flex-col gap-5 border-line-strong p-4 max-wide:border-t wide:overflow-y-auto wide:border-l wide:p-5">
          <TextField
            select
            label="Attempt"
            value={solution.id}
            onChange={({ target }) => leave(() => setAttemptId(target.value))}
            fullWidth
          >
            {student.solutions.map(({ id, submittedAt }, attemptIndex) => (
              <MenuItem key={id} value={id}>
                {attemptIndex + 1}.{" "}
                {submittedAt ? formatDateTime(submittedAt) : "Draft"}
                {id === latest?.id && " (counts)"}
              </MenuItem>
            ))}
          </TextField>

          {solution.submittedAt ? (
            <GradeSolutionForm
              // a new evaluation brings new points
              key={`${solution.id} ${solution.feedback?.id}`}
              courseId={courseId}
              assessmentId={assessmentId}
              studentId={currentId}
              exercise={exercise}
              solution={solution}
              isLatest={solution.id === latest?.id}
              onHasChanges={setHasChanges}
            />
          ) : (
            <p className="text-fg-muted">
              This attempt is not submitted yet, so it can&apos;t be graded.
            </p>
          )}

          <Button
            startIcon={<ContentCopy />}
            onClick={copyId}
            sx={{ alignSelf: "flex-start" }}
          >
            Copy student id
          </Button>
        </div>
      </div>
    </FullScreenDialog>
  );
}
