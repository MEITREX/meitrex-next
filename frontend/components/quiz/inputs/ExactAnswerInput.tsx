import { TextField } from "@mui/material";
import type { ExactAnswerData } from "../questionData";
import type { InputProps } from "./QuestionInput";
import { QuestionText } from "./QuestionText";

export function ExactAnswerInput({
  question,
  answer,
  onChange,
}: InputProps<ExactAnswerData>) {
  return (
    <div className="flex flex-col gap-4">
      <QuestionText value={question.text} />
      <TextField
        label="Your answer"
        value={answer.text ?? ""}
        onChange={(event) => onChange({ text: event.target.value })}
        helperText={
          question.caseSensitive
            ? "Upper and lower case letters matter."
            : undefined
        }
        fullWidth
        slotProps={{
          htmlInput: {
            maxLength: 255,
            autoComplete: "off",
            autoCapitalize: "none",
            spellCheck: false,
          },
        }}
        sx={{ maxWidth: 480 }}
      />
    </div>
  );
}
