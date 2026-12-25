import { FormSection } from "@/components/Form";
import { RichTextEditor } from "@/components/RichTextEditor";
import { Add } from "@mui/icons-material";
import { Button, Checkbox, FormControlLabel } from "@mui/material";
import { type AnswerDraft, type DraftOf, emptyAnswer } from "../drafts";
import { ListEntry, listControls } from "./ListEntry";
import { OptionalRichText } from "./OptionalRichText";
import type { FormProps } from "./QuestionForm";

export function MultipleChoiceForm({
  draft,
  update,
  mediaRecords,
}: FormProps<DraftOf<"MULTIPLE_CHOICE">>) {
  const setAnswers = (answers: AnswerDraft[]) =>
    update((prev) => ({ ...prev, answers }));
  const change = (key: number, fields: Partial<AnswerDraft>) =>
    update((prev) => ({
      ...prev,
      answers: prev.answers.map((answer) =>
        answer.key === key ? { ...answer, ...fields } : answer,
      ),
    }));

  return (
    <FormSection
      title="Answers *"
      subtitle="Students see them in a random order."
    >
      {draft.answers.map((answer, i) => (
        <ListEntry
          key={answer.key}
          title={`Answer ${i + 1}`}
          {...listControls(draft.answers, i, setAnswers)}
        >
          <RichTextEditor
            _allRecords={mediaRecords}
            label="Text"
            required
            initialValue={answer.text}
            onChange={(text) => change(answer.key, { text })}
          />
          <FormControlLabel
            label="This answer is right"
            control={
              <Checkbox
                checked={answer.correct}
                onChange={(_, correct) => change(answer.key, { correct })}
              />
            }
          />
          <OptionalRichText
            label="Feedback"
            value={answer.feedback}
            onChange={(feedback) => change(answer.key, { feedback })}
            mediaRecords={mediaRecords}
          />
        </ListEntry>
      ))}
      <Button
        startIcon={<Add />}
        onClick={() => setAnswers([...draft.answers, emptyAnswer()])}
      >
        Add answer
      </Button>
    </FormSection>
  );
}
