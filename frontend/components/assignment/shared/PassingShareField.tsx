import { TextField } from "@mui/material";

/** Percent typed by the user as a share between 0 and 1, or undefined. */
export function shareOf(percent: string) {
  const value = Number(percent.replace(",", "."));
  return percent.trim() !== "" && value >= 0 && value <= 100
    ? value / 100
    : undefined;
}

export function percentOf(share: number) {
  return String(Math.round(share * 10_000) / 100);
}

/** How much of the credits a student needs to pass. */
export function PassingShareField({
  value,
  onChange,
}: {
  value: string;
  onChange: (percent: string) => void;
}) {
  const isInvalid = shareOf(value) === undefined;
  return (
    <TextField
      label="Needed to pass (%)"
      required
      value={value}
      onChange={(event) => onChange(event.target.value)}
      error={isInvalid}
      helperText={isInvalid && "Between 0 and 100"}
      slotProps={{ htmlInput: { inputMode: "decimal" } }}
    />
  );
}
