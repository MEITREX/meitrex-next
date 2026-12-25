import { allSkillsQuery } from "@/__generated__/allSkillsQuery.graphql";
import { MediaRecordSelector$key } from "@/__generated__/MediaRecordSelector.graphql";
import { Form } from "@/components/Form";
import ItemFormSection, {
  type CreateItem,
  type Item,
} from "@/components/form-sections/item/ItemFormSection";
import { AppDialog } from "@/components/ui/AppDialog";
import { useConfirmation } from "@/src/useConfirmation";
import { Alert, Button } from "@mui/material";
import { useState } from "react";
import type { PreloadedQuery } from "react-relay";
import { draftProblems, emptyDraft, toDraft } from "./drafts";
import { errorText } from "@/src/request";
import { QuestionForm } from "./forms/QuestionForm";
import {
  QUESTION_KIND_LABELS,
  type QuestionData,
  type QuestionKind,
} from "./questionData";
import { useSaveQuestion } from "./useSaveQuestion";

const EMPTY_ITEM: CreateItem = {
  associatedBloomLevels: [],
  associatedSkills: [],
};

/** Edits a question, or adds one if `source` is only a type. */
export function QuestionDialog({
  source,
  assessmentId,
  mediaRecords,
  allSkillsQueryRef,
  onSaved,
  onClose,
}: {
  source: QuestionData | QuestionKind;
  assessmentId: string;
  mediaRecords: MediaRecordSelector$key;
  allSkillsQueryRef: PreloadedQuery<allSkillsQuery> | undefined | null;
  onSaved: () => void;
  onClose: () => void;
}) {
  const question = typeof source === "string" ? null : source;
  const type = typeof source === "string" ? source : source.type;

  const [initial] = useState(() => ({
    draft: question ? toDraft(question) : emptyDraft(type),
    item: question?.item ?? EMPTY_ITEM,
  }));
  const [draft, setDraft] = useState(initial.draft);
  const [item, setItem] = useState<Item | CreateItem>(initial.item);
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setSaving] = useState(false);
  const save = useSaveQuestion(assessmentId);
  const confirm = useConfirmation();

  const problems = draftProblems(draft);
  // The section of the item says itself what is missing there.
  const isItemComplete =
    item.associatedBloomLevels.length > 0 && item.associatedSkills.length > 0;

  async function handleSave() {
    setError(null);
    setSaving(true);
    try {
      await save(draft, item, question?.id ?? null);
    } catch (error) {
      setError(errorText(error));
      setSaving(false);
      return;
    }
    onSaved();
    onClose();
  }

  async function handleClose() {
    if (isSaving) return;
    const isChanged = draft !== initial.draft || item !== initial.item;
    if (
      !isChanged ||
      (await confirm({
        title: "Discard your changes?",
        message: "This question has changes that are not saved.",
        confirmText: "Discard",
      }))
    ) {
      onClose();
    }
  }

  return (
    <AppDialog
      open
      size="md"
      title={`${question ? "Edit" : "Add"} question: ${QUESTION_KIND_LABELS[type].toLowerCase()}`}
      onClose={handleClose}
      actions={
        <>
          <Button disabled={isSaving} onClick={handleClose}>
            Cancel
          </Button>
          <Button
            variant="contained"
            disabled={problems.length > 0 || !isItemComplete}
            loading={isSaving}
            onClick={handleSave}
          >
            Save
          </Button>
        </>
      }
    >
      {/* room for the toolbar of the first editor */}
      <div className="pt-3">
        <Form>
          <QuestionForm
            draft={draft}
            update={setDraft}
            mediaRecords={mediaRecords}
          />
          <ItemFormSection
            operation="edit"
            item={item}
            setItem={setItem}
            allSkillsQueryRef={allSkillsQueryRef}
            required
          />
        </Form>
      </div>
      <div className="mt-4 flex flex-col gap-2">
        {problems.length > 0 && (
          <Alert severity="info">
            To save the question:
            <ul className="list-disc pl-4">
              {problems.map((problem) => (
                <li key={problem}>{problem}</li>
              ))}
            </ul>
          </Alert>
        )}
        {error && <Alert severity="error">{error}</Alert>}
      </div>
    </AppDialog>
  );
}
