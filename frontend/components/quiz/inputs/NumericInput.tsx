import { Button, InputAdornment, TextField } from "@mui/material";
import { parseNumber } from "../parseNumber";
import type { NumericData } from "../questionData";
import type { InputProps } from "./QuestionInput";
import { QuestionText } from "./QuestionText";

export function NumericInput({
  question,
  answer,
  onChange,
}: InputProps<NumericData>) {
  const text = answer.text ?? "";
  const number = parseNumber(text);
  const isInvalid = text.trim() !== "" && number === null;

  return (
    <div className="flex flex-col gap-4">
      <QuestionText value={question.text} />
      <TextField
        label="Your answer"
        value={text}
        onChange={(event) => onChange({ text: event.target.value })}
        error={isInvalid}
        helperText={
          isInvalid
            ? "Enter a number, for example 3.5 or -2."
            : number !== null && text.includes(",")
              ? `Read as ${number}`
              : undefined
        }
        fullWidth
        slotProps={{
          htmlInput: { inputMode: "decimal", autoComplete: "off" },
          input: {
            // The number pads of phones have no minus sign.
            endAdornment: (
              <InputAdornment position="end">
                <Button
                  aria-label="Change the sign"
                  onClick={() =>
                    onChange({
                      text: /^\s*[-−–]/.test(text)
                        ? text.replace(/^\s*[-−–]/, "")
                        : `-${text.trim().replace(/^\+/, "")}`,
                    })
                  }
                  sx={{ minWidth: 44 }}
                >
                  ±
                </Button>
              </InputAdornment>
            ),
          },
        }}
        sx={{ maxWidth: 320 }}
      />
    </div>
  );
}
