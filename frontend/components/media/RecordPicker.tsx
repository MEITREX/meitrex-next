import { MenuItem, TextField } from "@mui/material";
import type { MediaRecordData } from "./mediaContent";

/** Chooses one of several files; nothing if there is only one. */
export function RecordPicker({
  label,
  record,
  records,
  onSelect,
}: {
  label: string;
  record: MediaRecordData;
  records: readonly MediaRecordData[];
  onSelect: (record: MediaRecordData) => void;
}) {
  if (records.length < 2) return null;
  return (
    <TextField
      select
      fullWidth
      size="small"
      label={label}
      value={record.id}
      onChange={(event) => {
        const next = records.find(({ id }) => id === event.target.value);
        if (next) onSelect(next);
      }}
    >
      {records.map(({ id, name }) => (
        <MenuItem key={id} value={id} sx={{ whiteSpace: "normal" }}>
          {name}
        </MenuItem>
      ))}
    </TextField>
  );
}
