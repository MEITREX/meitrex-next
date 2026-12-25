import { FormSection } from "@/components/Form";
import { RichTextEditor } from "@/components/RichTextEditor";
import { Checkbox, FormControlLabel, TextField } from "@mui/material";
import type { DraftOf } from "../drafts";
import { OptionalRichText } from "./OptionalRichText";
import type { FormProps } from "./QuestionForm";
import { StringList } from "./StringList";

export function ExactAnswerForm({
  draft,
  update,
  mediaRecords,
}: FormProps<DraftOf<"EXACT_ANSWER">>) {
  return (
    <FormSection
      title="Answer *"
      subtitle="Every text you enter here counts as right."
    >
      <StringList
        label="Right answers"
        required
        values={draft.correctAnswers}
        onChange={(correctAnswers) =>
          update((prev) => ({ ...prev, correctAnswers }))
        }
      />
      <FormControlLabel
        label="Upper and lower case matter"
        control={
          <Checkbox
            checked={draft.caseSensitive}
            onChange={(_, caseSensitive) =>
              update((prev) => ({ ...prev, caseSensitive }))
            }
          />
        }
      />
      <OptionalRichText
        label="Feedback for wrong answers"
        value={draft.feedback}
        onChange={(feedback) => update((prev) => ({ ...prev, feedback }))}
        mediaRecords={mediaRecords}
      />
    </FormSection>
  );
}

export function NumericForm({
  draft,
  update,
  mediaRecords,
}: FormProps<DraftOf<"NUMERIC">>) {
  return (
    <FormSection
      title="Answer *"
      subtitle="Answers count as right if they differ by no more than the tolerance."
    >
      <div className="flex w-full flex-wrap gap-3">
        <TextField
          label="Right answer"
          required
          value={draft.correctAnswer}
          onChange={(event) =>
            update((prev) => ({ ...prev, correctAnswer: event.target.value }))
          }
          sx={{ width: 180 }}
        />
        <TextField
          label="Tolerance"
          required
          value={draft.tolerance}
          onChange={(event) =>
            update((prev) => ({ ...prev, tolerance: event.target.value }))
          }
          slotProps={{ htmlInput: { inputMode: "decimal" } }}
          sx={{ width: 140 }}
        />
      </div>
      <OptionalRichText
        label="Feedback for wrong answers"
        value={draft.feedback}
        onChange={(feedback) => update((prev) => ({ ...prev, feedback }))}
        mediaRecords={mediaRecords}
      />
    </FormSection>
  );
}

export function SelfAssessmentForm({
  draft,
  update,
  mediaRecords,
}: FormProps<DraftOf<"SELF_ASSESSMENT">>) {
  return (
    <FormSection
      title="Sample solution *"
      subtitle="Students compare their answer with it and judge themselves."
    >
      <RichTextEditor
        _allRecords={mediaRecords}
        label="Sample solution"
        required
        initialValue={draft.solutionSuggestion}
        onChange={(solutionSuggestion) =>
          update((prev) => ({ ...prev, solutionSuggestion }))
        }
      />
    </FormSection>
  );
}
