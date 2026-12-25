import { FormSection } from "@/components/Form";
import { RichTextEditor } from "@/components/RichTextEditor";
import { Add } from "@mui/icons-material";
import { Button } from "@mui/material";
import { type DraftOf, emptyPair, type PairDraft } from "../drafts";
import { ListEntry, listControls } from "./ListEntry";
import { OptionalRichText } from "./OptionalRichText";
import type { FormProps } from "./QuestionForm";

export function AssociationForm({
  draft,
  update,
  mediaRecords,
}: FormProps<DraftOf<"ASSOCIATION">>) {
  const setPairs = (pairs: PairDraft[]) =>
    update((prev) => ({ ...prev, pairs }));
  const change = (key: number, fields: Partial<PairDraft>) =>
    update((prev) => ({
      ...prev,
      pairs: prev.pairs.map((pair) =>
        pair.key === key ? { ...pair, ...fields } : pair,
      ),
    }));

  return (
    <FormSection
      title="Pairs *"
      subtitle="Students get both sides in a random order."
    >
      {draft.pairs.map((pair, i) => (
        <ListEntry
          key={pair.key}
          title={`Pair ${i + 1}`}
          {...listControls(draft.pairs, i, setPairs)}
        >
          <RichTextEditor
            _allRecords={mediaRecords}
            label="Left side"
            required
            initialValue={pair.left}
            onChange={(left) => change(pair.key, { left })}
          />
          <RichTextEditor
            _allRecords={mediaRecords}
            label="Right side"
            required
            initialValue={pair.right}
            onChange={(right) => change(pair.key, { right })}
          />
          <OptionalRichText
            label="Feedback for wrong answers"
            value={pair.feedback}
            onChange={(feedback) => change(pair.key, { feedback })}
            mediaRecords={mediaRecords}
          />
        </ListEntry>
      ))}
      <Button
        startIcon={<Add />}
        onClick={() => setPairs([...draft.pairs, emptyPair()])}
      >
        Add pair
      </Button>
    </FormSection>
  );
}
