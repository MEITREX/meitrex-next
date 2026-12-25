import { FormControlLabel, Switch, TextField } from "@mui/material";
import { type ReactNode, useState } from "react";

export function useHandInFilter() {
  const [search, setSearch] = useState("");
  const [onlyUngraded, setOnlyUngraded] = useState(false);
  return { search, setSearch, onlyUngraded, setOnlyUngraded };
}

export type HandInFilterState = ReturnType<typeof useHandInFilter>;

/** Whether each word of the search is somewhere in the text. */
export function matchesSearch(search: string, text: string) {
  return search
    .toLowerCase()
    .split(/[\s,]+/)
    .every((word) => text.toLowerCase().includes(word));
}

export function HandInFilter({
  filter,
  label = "Search students",
  children,
}: {
  filter: HandInFilterState;
  label?: string;
  /** Further fields, shown first. */
  children?: ReactNode;
}) {
  return (
    <div className="mb-4 flex flex-wrap items-center gap-x-4 gap-y-2">
      {children}
      <TextField
        label={label}
        type="search"
        size="small"
        value={filter.search}
        onChange={(event) => filter.setSearch(event.target.value)}
        sx={{ width: { xs: "100%", sm: 280 } }}
      />
      <FormControlLabel
        label="Only not graded"
        control={
          <Switch
            checked={filter.onlyUngraded}
            onChange={(_, isOn) => filter.setOnlyUngraded(isOn)}
          />
        }
      />
    </div>
  );
}
