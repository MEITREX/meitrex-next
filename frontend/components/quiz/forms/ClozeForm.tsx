import { FormSection } from "@/components/Form";
import { RichTextEditor } from "@/components/RichTextEditor";
import { Add } from "@mui/icons-material";
import {
  Button,
  FormControlLabel,
  Radio,
  RadioGroup,
  TextField,
} from "@mui/material";
import {
  type ClozeElementDraft,
  type DraftOf,
  emptyBlank,
  emptyText,
} from "../drafts";
import { ListEntry, listControls } from "./ListEntry";
import { OptionalRichText } from "./OptionalRichText";
import type { FormProps } from "./QuestionForm";
import { StringList } from "./StringList";

export function ClozeForm({
  draft,
  update,
  mediaRecords,
}: FormProps<DraftOf<"CLOZE">>) {
  const setElements = (elements: ClozeElementDraft[]) =>
    update((prev) => ({ ...prev, elements }));
  const change = (
    key: number,
    fields: { text?: string; correctAnswer?: string; feedback?: string },
  ) =>
    update((prev) => ({
      ...prev,
      elements: prev.elements.map((element) =>
        element.key === key
          ? ({ ...element, ...fields } as ClozeElementDraft)
          : element,
      ),
    }));

  return (
    <>
      <FormSection
        title="Text with blanks *"
        subtitle="Texts and blanks follow each other in this order."
      >
        {draft.elements.map((element, i) => (
          <ListEntry
            key={element.key}
            title={`${i + 1}. ${element.kind === "text" ? "Text" : "Blank"}`}
            {...listControls(draft.elements, i, setElements)}
          >
            {element.kind === "text" ? (
              <RichTextEditor
                _allRecords={mediaRecords}
                label="Text"
                required
                initialValue={element.text}
                onChange={(text) => change(element.key, { text })}
              />
            ) : (
              <>
                <TextField
                  label="Right answer"
                  required
                  value={element.correctAnswer}
                  onChange={(event) =>
                    change(element.key, { correctAnswer: event.target.value })
                  }
                  slotProps={{ htmlInput: { maxLength: 255 } }}
                  sx={{ width: { xs: "100%", sm: 560 }, maxWidth: "100%" }}
                />
                <OptionalRichText
                  label="Feedback for wrong answers"
                  value={element.feedback}
                  onChange={(feedback) => change(element.key, { feedback })}
                  mediaRecords={mediaRecords}
                />
              </>
            )}
          </ListEntry>
        ))}
        <div className="flex flex-wrap gap-2">
          <Button
            startIcon={<Add />}
            onClick={() => setElements([...draft.elements, emptyText()])}
          >
            Add text
          </Button>
          <Button
            startIcon={<Add />}
            onClick={() => setElements([...draft.elements, emptyBlank()])}
          >
            Add blank
          </Button>
        </div>
      </FormSection>

      <FormSection title="How to answer">
        <RadioGroup
          aria-label="How to answer"
          value={draft.showBlanksList ? "choose" : "type"}
          onChange={(_, value) =>
            update((prev) => ({ ...prev, showBlanksList: value === "choose" }))
          }
        >
          <FormControlLabel
            value="choose"
            control={<Radio />}
            label="Choose from a list"
          />
          <FormControlLabel
            value="type"
            control={<Radio />}
            label="Type the answers"
          />
        </RadioGroup>
        {draft.showBlanksList && (
          <StringList
            label="Additional wrong answers"
            values={draft.wrongAnswers}
            onChange={(wrongAnswers) =>
              update((prev) => ({ ...prev, wrongAnswers }))
            }
          />
        )}
      </FormSection>
    </>
  );
}
