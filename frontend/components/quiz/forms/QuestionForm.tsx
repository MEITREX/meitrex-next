import { MediaRecordSelector$key } from "@/__generated__/MediaRecordSelector.graphql";
import { FormSection } from "@/components/Form";
import { RichTextEditor } from "@/components/RichTextEditor";
import type { QuestionDraft } from "../drafts";
import { AssociationForm } from "./AssociationForm";
import { ClozeForm } from "./ClozeForm";
import { MultipleChoiceForm } from "./MultipleChoiceForm";
import { OptionalRichText } from "./OptionalRichText";
import { ExactAnswerForm, NumericForm, SelfAssessmentForm } from "./TextForms";

export type FormProps<D> = {
  draft: D;
  /** Takes a function, because several editors may report changes at once. */
  update: (change: (draft: D) => D) => void;
  mediaRecords: MediaRecordSelector$key;
};

/** All fields of a question, except skills and levels. */
export function QuestionForm({
  draft,
  update,
  mediaRecords,
}: FormProps<QuestionDraft>) {
  return (
    <>
      {draft.type !== "CLOZE" && (
        <FormSection title="Question *">
          <RichTextEditor
            _allRecords={mediaRecords}
            label="Text"
            required
            initialValue={draft.text}
            onChange={(text) => update((prev) => ({ ...prev, text }))}
          />
        </FormSection>
      )}
      <TypeFields draft={draft} update={update} mediaRecords={mediaRecords} />
      <FormSection
        title="Hint"
        subtitle="Using a hint is counted in the result."
      >
        <OptionalRichText
          label="Hint"
          value={draft.hint}
          onChange={(hint) => update((prev) => ({ ...prev, hint }))}
          mediaRecords={mediaRecords}
        />
      </FormSection>
    </>
  );
}

function TypeFields({ draft, update, mediaRecords }: FormProps<QuestionDraft>) {
  // The type of a draft never changes, so the forms may narrow it.
  const props = <D extends QuestionDraft>(narrowed: D): FormProps<D> => ({
    draft: narrowed,
    update: update as unknown as FormProps<D>["update"],
    mediaRecords,
  });

  switch (draft.type) {
    case "MULTIPLE_CHOICE":
      return <MultipleChoiceForm {...props(draft)} />;
    case "CLOZE":
      return <ClozeForm {...props(draft)} />;
    case "ASSOCIATION":
      return <AssociationForm {...props(draft)} />;
    case "EXACT_ANSWER":
      return <ExactAnswerForm {...props(draft)} />;
    case "NUMERIC":
      return <NumericForm {...props(draft)} />;
    case "SELF_ASSESSMENT":
      return <SelfAssessmentForm {...props(draft)} />;
  }
}
