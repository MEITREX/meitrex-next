import { EditOutlined } from "@mui/icons-material";
import { IconButton } from "@mui/material";
import { creditsText } from "../grading/model";
import { type ExerciseDraft, exerciseCredits, partLabels } from "./model";
import { PartMenu } from "./PartMenu";

type Actions = {
  onEdit: (index: number) => void;
  onMove: (from: number, to: number) => void;
  onDelete: (index: number) => void;
};

/** The exercises of an assignment, with buttons for those who may change it. */
export function ExerciseList({
  exercises,
  actions,
  disabled = false,
}: {
  exercises: readonly ExerciseDraft[];
  /** Left out to only show the list. */
  actions?: Actions;
  /** While a change is being saved. */
  disabled?: boolean;
}) {
  return (
    <ul className="flex flex-col gap-2">
      {exercises.map((exercise, index) => {
        const labels = partLabels(exercise, index);
        const parts = exercise.subexercises.map(
          ({ credits }, partIndex) =>
            `${labels.subexercises[partIndex]}: ${credits}`,
        );
        return (
          <li
            key={exercise.key}
            className="flex items-center gap-2 rounded-box border border-line-strong bg-surface py-2 pr-2 pl-4"
          >
            <div className="min-w-0 grow">
              <h3 className="text-base font-medium wrap-anywhere">
                Exercise {labels.exercise}
              </h3>
              <p className="text-sm text-fg-muted wrap-anywhere">
                {creditsText(exerciseCredits(exercise) ?? 0)}
                {parts.length > 0 && ` (${parts.join(", ")})`}
              </p>
            </div>
            {actions && (
              <>
                <IconButton
                  aria-label={`Edit exercise ${labels.exercise}`}
                  disabled={disabled}
                  onClick={() => actions.onEdit(index)}
                >
                  <EditOutlined />
                </IconButton>
                <PartMenu
                  name={`exercise ${labels.exercise}`}
                  index={index}
                  count={exercises.length}
                  disabled={disabled}
                  onMove={actions.onMove}
                  onDelete={() => actions.onDelete(index)}
                />
              </>
            )}
          </li>
        );
      })}
    </ul>
  );
}
