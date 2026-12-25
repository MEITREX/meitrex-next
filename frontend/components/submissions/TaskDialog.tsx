import type { TaskDialogAddMutation } from "@/__generated__/TaskDialogAddMutation.graphql";
import type { TaskDialogUpdateMutation } from "@/__generated__/TaskDialogUpdateMutation.graphql";
import { PartSkills } from "@/components/assignment/exercises/PartSkills";
import { toRequestError, useRequest } from "@/src/request";
import type { CreateItem } from "@/components/form-sections/item/ItemFormSection";
import { AppDialog } from "@/components/ui/AppDialog";
import { Alert, Button, TextField } from "@mui/material";
import { useState } from "react";
import { graphql } from "react-relay";
import { wholeNumberOf } from "./model";
import type { Task } from "./TaskCard";

/** Adds a task, or edits an existing one. Mount it to open it. */
export function TaskDialog({
  courseId,
  assessmentId,
  task,
  otherNumbers,
  onSaved,
  onClose,
}: {
  courseId: string;
  assessmentId: string;
  /** Left out to add a new one. */
  task?: Task;
  /** Numbers of the other tasks, because each may be used only once. */
  otherNumbers: readonly number[];
  onSaved: () => Promise<void>;
  onClose: () => void;
}) {
  const [name, setName] = useState(task?.name ?? "");
  const [number, setNumber] = useState(
    String(task?.number ?? Math.max(0, ...otherNumbers) + 1),
  );
  const [points, setPoints] = useState(String(task?.maxScore ?? 10));
  const [skills, setSkills] = useState<CreateItem>({
    associatedBloomLevels: [...(task?.item.associatedBloomLevels ?? [])],
    associatedSkills: (task?.item.associatedSkills ?? []).map(
      ({ skillName, skillCategory, isCustomSkill }) => ({
        skillName,
        skillCategory,
        isCustomSkill,
      }),
    ),
  });
  const [error, setError] = useState<string>();

  const [add, isAdding] = useRequest<TaskDialogAddMutation>(graphql`
    mutation TaskDialogAddMutation(
      $assessmentId: UUID!
      $item: CreateItemInput!
      $task: InputTaskWithoutItem!
    ) {
      mutateSubmission(assessmentId: $assessmentId) {
        addTask(
          assessmentId: $assessmentId
          item: $item
          submissionInput: $task
        ) {
          assessmentId
        }
      }
    }
  `);
  const [update, isUpdating] = useRequest<TaskDialogUpdateMutation>(graphql`
    mutation TaskDialogUpdateMutation(
      $assessmentId: UUID!
      $item: ItemInput!
      $task: InputTask!
    ) {
      mutateSubmission(assessmentId: $assessmentId) {
        updateTask(
          assessmentId: $assessmentId
          item: $item
          submissionInput: $task
        ) {
          assessmentId
        }
      }
    }
  `);
  const isSaving = isAdding || isUpdating;

  const parsedNumber = wholeNumberOf(number);
  const parsedPoints = wholeNumberOf(points);
  const isNumberTaken =
    parsedNumber !== undefined && otherNumbers.includes(parsedNumber);
  const lacksSkills =
    skills.associatedSkills.length === 0 ||
    skills.associatedBloomLevels.length === 0;
  const isValid =
    name.trim() !== "" &&
    parsedNumber !== undefined &&
    !isNumberTaken &&
    parsedPoints !== undefined &&
    // older tasks can lack skills, and must stay editable
    (!!task || !lacksSkills);

  async function save() {
    if (parsedNumber === undefined || parsedPoints === undefined) return;
    setError(undefined);
    const values = {
      name: name.trim(),
      number: parsedNumber,
      maxScore: parsedPoints,
    };
    try {
      if (task) {
        await update({
          assessmentId,
          item: { id: task.item.id, ...skills },
          task: { itemId: task.itemId, ...values },
        });
      } else {
        await add({ assessmentId, item: skills, task: values });
      }
      await onSaved();
      onClose();
    } catch (cause) {
      setError(toRequestError(cause).message);
    }
  }

  return (
    <AppDialog
      open
      title={task ? "Edit task" : "Add task"}
      size="md"
      onClose={onClose}
      actions={
        <>
          <Button disabled={isSaving} onClick={onClose}>
            Cancel
          </Button>
          <Button
            variant="contained"
            loading={isSaving}
            disabled={!isValid}
            onClick={save}
          >
            {task ? "Save" : "Add"}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-4 pt-2">
        {error && <Alert severity="error">{error}</Alert>}
        <TextField
          label="Name"
          required
          fullWidth
          value={name}
          onChange={(event) => setName(event.target.value)}
        />
        <div className="grid grid-cols-2 items-start gap-3">
          <TextField
            label="Number"
            required
            value={number}
            onChange={(event) => setNumber(event.target.value)}
            error={
              isNumberTaken ||
              (number.trim() !== "" && parsedNumber === undefined)
            }
            helperText={
              isNumberTaken ? "Another task has this number" : undefined
            }
            slotProps={{ htmlInput: { inputMode: "numeric" } }}
          />
          <TextField
            label="Maximum points"
            required
            value={points}
            onChange={(event) => setPoints(event.target.value)}
            error={points.trim() !== "" && parsedPoints === undefined}
            helperText="Whole points only"
            slotProps={{ htmlInput: { inputMode: "numeric" } }}
          />
        </div>
        <PartSkills
          courseId={courseId}
          skills={skills}
          onChange={setSkills}
          required={!task}
        />
      </div>
    </AppDialog>
  );
}
