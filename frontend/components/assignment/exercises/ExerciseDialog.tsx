import type { CreateItem } from "@/components/form-sections/item/ItemFormSection";
import { AppDialog } from "@/components/ui/AppDialog";
import { Add, ExpandMore } from "@mui/icons-material";
import {
  Accordion,
  AccordionDetails,
  AccordionSummary,
  Alert,
  Button,
  MenuItem,
  TextField,
} from "@mui/material";
import { type SetStateAction, useState } from "react";
import { formatCredits } from "../grading/model";
import { toRequestError } from "@/src/request";
import {
  creditsOf,
  emptyPart,
  type ExerciseDraft,
  exerciseCredits,
  moved,
  type PartDraft,
  partLabels,
} from "./model";
import { PartMenu } from "./PartMenu";
import { PartSkills } from "./PartSkills";

/** Adds or edits one exercise with its subexercises. Mount it to open it. */
export function ExerciseDialog({
  courseId,
  initial,
  index,
  isNew,
  hasGradings = false,
  onSave,
  onClose,
}: {
  courseId: string;
  initial: ExerciseDraft;
  /** Position on the sheet, for exercises without a number. */
  index: number;
  isNew: boolean;
  /** Students already have credits on this assignment. */
  hasGradings?: boolean;
  onSave: (draft: ExerciseDraft) => Promise<void> | void;
  onClose: () => void;
}) {
  const [draft, setDraft] = useState(initial);
  const [skillsKey, setSkillsKey] = useState(initial.key);
  const [isSaving, setSaving] = useState(false);
  const [error, setError] = useState<string>();

  const labels = partLabels(draft, index);
  const total = exerciseCredits(draft);
  const hasSubexercises = draft.subexercises.length > 0;
  const parts: PartDraft[] = [draft, ...draft.subexercises];
  const skillsPart = parts.find(({ key }) => key === skillsKey) ?? draft;

  function changePart(key: string, change: (part: PartDraft) => PartDraft) {
    setDraft((old) =>
      old.key === key
        ? { ...old, ...change(old) }
        : {
            ...old,
            subexercises: old.subexercises.map((part) =>
              part.key === key ? change(part) : part,
            ),
          },
    );
  }

  function changeSkills(action: SetStateAction<CreateItem>) {
    changePart(skillsPart.key, (part) => ({
      ...part,
      skillsChanged: true,
      skills: typeof action === "function" ? action(part.skills) : action,
    }));
  }

  async function save() {
    setSaving(true);
    setError(undefined);
    try {
      await onSave(draft);
      onClose();
    } catch (cause) {
      setError(toRequestError(cause).message);
      setSaving(false);
    }
  }

  const creditsError = (text: string) =>
    text.trim() !== "" && creditsOf(text) === undefined;

  return (
    <AppDialog
      open
      title={isNew ? "Add exercise" : "Edit exercise"}
      onClose={onClose}
      size="md"
      actions={
        <>
          <Button disabled={isSaving} onClick={onClose}>
            Cancel
          </Button>
          <Button
            variant="contained"
            loading={isSaving}
            disabled={total === undefined}
            onClick={save}
          >
            Save
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-4 pt-2">
        {error && <Alert severity="error">{error}</Alert>}
        {hasGradings && (
          <Alert severity="info">
            Students already have points. Results are worked out again after a
            change, and new parts count as not graded.
          </Alert>
        )}

        <div className="grid grid-cols-2 gap-3">
          <TextField
            label="Number"
            value={draft.number}
            placeholder={labels.exercise}
            slotProps={{ inputLabel: { shrink: true } }}
            onChange={({ target }) =>
              changePart(draft.key, (part) => ({
                ...part,
                number: target.value,
              }))
            }
          />
          <TextField
            label="Points"
            required
            value={
              hasSubexercises
                ? total === undefined
                  ? ""
                  : formatCredits(total)
                : draft.credits
            }
            disabled={hasSubexercises}
            helperText={hasSubexercises && "Sum of the subexercises"}
            error={!hasSubexercises && creditsError(draft.credits)}
            onChange={({ target }) =>
              changePart(draft.key, (part) => ({
                ...part,
                credits: target.value,
              }))
            }
            slotProps={{
              htmlInput: { inputMode: "decimal" },
              inputLabel: hasSubexercises ? { shrink: true } : undefined,
            }}
          />
        </div>

        <section className="flex flex-col gap-3">
          <h3 className="text-base font-medium">Subexercises</h3>
          {!hasSubexercises && (
            <p className="text-fg-muted">
              None. The exercise is graded as a whole.
            </p>
          )}
          {draft.subexercises.map((part, partIndex) => (
            <div key={part.key} className="flex items-start gap-2">
              <TextField
                label="Number"
                value={part.number}
                placeholder={labels.subexercises[partIndex]}
                slotProps={{ inputLabel: { shrink: true } }}
                onChange={({ target }) =>
                  changePart(part.key, (old) => ({
                    ...old,
                    number: target.value,
                  }))
                }
                sx={{ flex: 1, minWidth: 0 }}
              />
              <TextField
                label="Points"
                required
                value={part.credits}
                error={creditsError(part.credits)}
                onChange={({ target }) =>
                  changePart(part.key, (old) => ({
                    ...old,
                    credits: target.value,
                  }))
                }
                slotProps={{ htmlInput: { inputMode: "decimal" } }}
                sx={{ flex: 1, minWidth: 0 }}
              />
              <div className="mt-1.5">
                <PartMenu
                  name={`subexercise ${labels.subexercises[partIndex]}`}
                  index={partIndex}
                  count={draft.subexercises.length}
                  onMove={(from, to) =>
                    setDraft((old) => ({
                      ...old,
                      subexercises: moved(old.subexercises, from, to),
                    }))
                  }
                  onDelete={() =>
                    setDraft((old) => ({
                      ...old,
                      subexercises: old.subexercises.filter(
                        ({ key }) => key !== part.key,
                      ),
                    }))
                  }
                />
              </div>
            </div>
          ))}
          <Button
            startIcon={<Add />}
            onClick={() =>
              setDraft((old) => ({
                ...old,
                subexercises: [...old.subexercises, emptyPart()],
              }))
            }
            sx={{ alignSelf: "flex-start" }}
          >
            Add subexercise
          </Button>
        </section>

        <Accordion
          disableGutters
          elevation={0}
          sx={{ border: 1, borderColor: "divider" }}
          slotProps={{ transition: { unmountOnExit: true } }}
        >
          <AccordionSummary expandIcon={<ExpandMore />}>
            Skills (optional)
          </AccordionSummary>
          <AccordionDetails>
            {hasSubexercises && (
              <TextField
                select
                label="Skills of"
                value={skillsPart.key}
                onChange={({ target }) => setSkillsKey(target.value)}
                fullWidth
                sx={{ mb: 2 }}
              >
                <MenuItem value={draft.key}>
                  Exercise {labels.exercise}
                </MenuItem>
                {draft.subexercises.map(({ key }, partIndex) => (
                  <MenuItem key={key} value={key}>
                    Subexercise {labels.subexercises[partIndex]}
                  </MenuItem>
                ))}
              </TextField>
            )}
            <PartSkills
              key={skillsPart.key}
              courseId={courseId}
              skills={skillsPart.skills}
              onChange={changeSkills}
            />
          </AccordionDetails>
        </Accordion>
      </div>
    </AppDialog>
  );
}
