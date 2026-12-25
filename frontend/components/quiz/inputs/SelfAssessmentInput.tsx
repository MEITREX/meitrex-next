import { RenderRichText } from "@/components/RichTextEditor";
import { Check, Close } from "@mui/icons-material";
import {
  Button,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
} from "@mui/material";
import { useId } from "react";
import type { SelfAssessmentData } from "../questionData";
import { useFocusWhenShown } from "../useFocusWhenShown";
import type { InputProps } from "./QuestionInput";
import { QuestionText } from "./QuestionText";

export function SelfAssessmentInput({
  question,
  answer,
  onChange,
}: InputProps<SelfAssessmentData>) {
  const id = useId();
  const solutionRef = useFocusWhenShown<HTMLDivElement>(
    answer.isSolutionOpen ?? false,
  );

  return (
    <div className="flex flex-col gap-4">
      <QuestionText value={question.text} />
      <TextField
        label="Your answer"
        value={answer.text ?? ""}
        onChange={(event) => onChange({ ...answer, text: event.target.value })}
        helperText="Only for you: your text is not sent."
        multiline
        minRows={3}
        fullWidth
      />
      {!answer.isSolutionOpen ? (
        <Button
          variant="outlined"
          onClick={() => onChange({ ...answer, isSolutionOpen: true })}
          sx={{ alignSelf: "start" }}
        >
          Compare with the sample solution
        </Button>
      ) : (
        <>
          <div
            ref={solutionRef}
            tabIndex={-1}
            className="rounded-box bg-surface-muted p-4 outline-hidden"
          >
            <h3 className="mb-1 text-sm font-medium text-fg-muted">
              Sample solution
            </h3>
            <RenderRichText value={question.solutionSuggestion} />
          </div>
          <div>
            <p id={id} className="mb-2">
              Was your answer right?
            </p>
            <ToggleButtonGroup
              exclusive
              aria-labelledby={id}
              value={answer.selfAssessedCorrect ?? null}
              onChange={(_, value: boolean | null) =>
                value !== null &&
                onChange({ ...answer, selfAssessedCorrect: value })
              }
            >
              <ToggleButton
                value={true}
                color="success"
                sx={{ gap: 1, px: 3, minHeight: 44 }}
              >
                <Check fontSize="small" />
                Yes
              </ToggleButton>
              <ToggleButton
                value={false}
                color="error"
                sx={{ gap: 1, px: 3, minHeight: 44 }}
              >
                <Close fontSize="small" />
                No
              </ToggleButton>
            </ToggleButtonGroup>
          </div>
        </>
      )}
    </div>
  );
}
