import { InputAdornment, TextField } from "@mui/material";
import { FIELD } from "./RulesSections";
import { isPositive, toNumber } from "./settings";

export const isPercentage = (text: string) =>
  toNumber(text) >= 0 && toNumber(text) <= 100;

export function CreditsField({
  value,
  disabled = false,
  helperText = "The tests share them by their weights",
  onChange,
}: {
  value: string;
  disabled?: boolean;
  helperText?: string;
  onChange: (value: string) => void;
}) {
  return (
    <TextField
      className={FIELD}
      required
      disabled={disabled}
      label="Points for the whole exercise"
      value={value}
      error={!!value && !isPositive(value)}
      helperText={helperText}
      onChange={(event) => onChange(event.target.value)}
      slotProps={{ htmlInput: { inputMode: "decimal" } }}
    />
  );
}

export function RequiredPercentageField({
  value,
  onChange,
}: {
  value: string;
  onChange: (value: string) => void;
}) {
  return (
    <TextField
      className={FIELD}
      required
      label="Needed to pass"
      value={value}
      error={!isPercentage(value)}
      helperText={isPercentage(value) ? undefined : "Between 0 and 100"}
      onChange={(event) => onChange(event.target.value)}
      slotProps={{
        htmlInput: { inputMode: "decimal" },
        input: {
          endAdornment: <InputAdornment position="end">%</InputAdornment>,
        },
      }}
    />
  );
}
