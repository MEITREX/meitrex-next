import type { ExercisesTabCreateMutation } from "@/__generated__/ExercisesTabCreateMutation.graphql";
import type { ExercisesTabDeleteMutation } from "@/__generated__/ExercisesTabDeleteMutation.graphql";
import type { ExercisesTabOrderMutation } from "@/__generated__/ExercisesTabOrderMutation.graphql";
import type { ExercisesTabUpdateMutation } from "@/__generated__/ExercisesTabUpdateMutation.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { useConfirmation } from "@/src/useConfirmation";
import { Add } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useMemo, useState } from "react";
import toast from "react-hot-toast";
import { graphql } from "react-relay";
import { creditsText } from "../grading/model";
import { toRequestError, useRequest } from "@/src/request";
import { ExerciseDialog } from "./ExerciseDialog";
import { ExerciseList } from "./ExerciseList";
import {
  emptyExercise,
  type ExerciseDraft,
  moved,
  partLabels,
  toDraft,
  toExerciseInput,
} from "./model";

/** Exercises of a stored assignment. Every change is saved at once. */
export function ExercisesTab({
  courseId,
  assessmentId,
  exercises,
  items,
  totalCredits,
  hasGradings,
  canEdit,
  onChanged,
}: {
  courseId: string;
  assessmentId: string;
  exercises: readonly Parameters<typeof toDraft>[0][];
  items: Parameters<typeof toDraft>[1];
  totalCredits: number;
  hasGradings: boolean;
  canEdit: boolean;
  /** Loads the assignment again: the server sums up credits and makes ids. */
  onChanged: () => Promise<void>;
}) {
  const confirm = useConfirmation();
  const [editing, setEditing] = useState<{
    draft: ExerciseDraft;
    index: number;
  }>();
  const drafts = useMemo(
    () => exercises.map((exercise) => toDraft(exercise, items)),
    [exercises, items],
  );

  const [create] = useRequest<ExercisesTabCreateMutation>(graphql`
    mutation ExercisesTabCreateMutation(
      $assessmentId: UUID!
      $input: CreateExerciseInput!
    ) {
      mutateAssignment(assessmentId: $assessmentId) {
        createExercise(input: $input) {
          itemId
        }
      }
    }
  `);
  const [update] = useRequest<ExercisesTabUpdateMutation>(graphql`
    mutation ExercisesTabUpdateMutation(
      $assessmentId: UUID!
      $input: UpdateExerciseInput!
    ) {
      mutateAssignment(assessmentId: $assessmentId) {
        updateExercise(input: $input) {
          itemId
        }
      }
    }
  `);
  const [remove] = useRequest<ExercisesTabDeleteMutation>(graphql`
    mutation ExercisesTabDeleteMutation($assessmentId: UUID!, $itemId: UUID!) {
      mutateAssignment(assessmentId: $assessmentId) {
        deleteExercise(itemId: $itemId)
      }
    }
  `);

  const [reorder] = useRequest<ExercisesTabOrderMutation>(graphql`
    mutation ExercisesTabOrderMutation(
      $assessmentId: UUID!
      $itemIds: [UUID!]!
    ) {
      mutateAssignment(assessmentId: $assessmentId) {
        updateExerciseOrder(itemIds: $itemIds) {
          exercises {
            itemId
          }
        }
      }
    }
  `);
  /** The server needs the complete order, so one move has to follow another. */
  const [isMoving, setMoving] = useState(false);

  async function move(from: number, to: number) {
    setMoving(true);
    try {
      const itemIds = moved(exercises, from, to).map(({ itemId }) => itemId);
      await reorder({ assessmentId, itemIds });
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
    // also after a failure: somebody else may have changed the exercises
    await onChanged();
    setMoving(false);
  }

  async function save(draft: ExerciseDraft) {
    const input = toExerciseInput(draft);
    if (draft.itemId) await update({ assessmentId, input });
    else await create({ assessmentId, input });
    await onChanged();
  }

  async function deleteExercise(index: number) {
    const { itemId } = drafts[index];
    if (!itemId) return;
    const isSure = await confirm({
      title: `Delete exercise ${partLabels(drafts[index], index).exercise}?`,
      message: "The points students have on it are deleted, too.",
      confirmText: "Delete",
      severity: "error",
    });
    if (!isSure) return;
    try {
      await remove({ assessmentId, itemId });
      await onChanged();
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  function addExercise() {
    const index = drafts.length;
    setEditing({ draft: emptyExercise(), index });
  }

  const addButton = canEdit && (
    <Button variant="outlined" startIcon={<Add />} onClick={addExercise}>
      Add exercise
    </Button>
  );

  return (
    <>
      {drafts.length === 0 ? (
        <EmptyState title="No exercises" action={addButton}>
          It is graded as a whole, with up to {creditsText(totalCredits)}.
        </EmptyState>
      ) : (
        <>
          <p className="mb-3 text-fg-muted">
            {creditsText(totalCredits)} in total
          </p>
          <ExerciseList
            exercises={drafts}
            disabled={isMoving}
            actions={
              canEdit
                ? {
                    onEdit: (index) =>
                      setEditing({ draft: drafts[index], index }),
                    onMove: move,
                    onDelete: deleteExercise,
                  }
                : undefined
            }
          />
          <div className="mt-3">{addButton}</div>
        </>
      )}

      {editing && (
        <ExerciseDialog
          courseId={courseId}
          initial={editing.draft}
          index={editing.index}
          isNew={!editing.draft.itemId}
          hasGradings={hasGradings}
          onSave={save}
          onClose={() => setEditing(undefined)}
        />
      )}
    </>
  );
}
