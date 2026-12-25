import { Chip } from "@mui/material";
import { without } from "lodash-es";
import { type ScoreName, scoreKinds, scoreNames } from "./scores";

/** Chooses which scores the chart and the history show. */
export function ScoreFilter({
  selected,
  onChange,
}: {
  selected: ScoreName[];
  onChange: (selected: ScoreName[]) => void;
}) {
  return (
    <div
      role="group"
      aria-label="Shown scores"
      className="flex flex-wrap gap-2"
    >
      {scoreNames.map((name) => {
        const { label, colour, icon: Icon } = scoreKinds[name];
        const isSelected = selected.includes(name);
        return (
          <Chip
            key={name}
            label={label}
            icon={
              <Icon sx={isSelected ? { color: `${colour} !important` } : {}} />
            }
            variant={isSelected ? "filled" : "outlined"}
            aria-pressed={isSelected}
            sx={{ height: 40, borderRadius: 20 }}
            onClick={() =>
              onChange(
                isSelected
                  ? without(selected, name)
                  : scoreNames.filter(
                      (x) => x === name || selected.includes(x),
                    ),
              )
            }
          />
        );
      })}
    </div>
  );
}
