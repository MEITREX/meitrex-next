import {
  Checkbox,
  FormControl,
  InputLabel,
  ListItemText,
  MenuItem,
  Select,
} from "@mui/material";
import { capitalize } from "lodash-es";
import { useId } from "react";

/** From easy to hard. */
const levels = [
  "REMEMBER",
  "UNDERSTAND",
  "APPLY",
  "ANALYZE",
  "EVALUATE",
  "CREATE",
] as const;

/** Chooses any number of levels of Bloom's taxonomy. */
export function BloomLevelSelect<T extends string>({
  label,
  value,
  onChange,
  required = false,
}: {
  label: string;
  value: readonly T[];
  onChange: (value: T[]) => void;
  required?: boolean;
}) {
  const labelId = useId();
  return (
    <FormControl required={required} className="w-full sm:w-96">
      <InputLabel id={labelId}>{label}</InputLabel>
      <Select
        multiple
        label={label}
        labelId={labelId}
        value={[...value]}
        onChange={({ target: { value } }) =>
          onChange(
            (typeof value === "string" ? value.split(",") : value) as T[],
          )
        }
        renderValue={(selected) => selected.map(capitalize).join(", ")}
      >
        {levels.map((level) => (
          <MenuItem key={level} value={level}>
            <Checkbox checked={value.includes(level as string as T)} />
            <ListItemText>{capitalize(level)}</ListItemText>
          </MenuItem>
        ))}
      </Select>
    </FormControl>
  );
}
