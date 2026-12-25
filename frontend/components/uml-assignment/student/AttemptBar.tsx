import { formatDateTime } from "@/components/assignment/shared/format";
import {
  Add,
  ChevronLeft,
  ChevronRight,
  KeyboardArrowDown,
  SaveOutlined,
  Send,
} from "@mui/icons-material";
import { Button, IconButton, Menu, MenuItem } from "@mui/material";
import { useState } from "react";
import { AttemptChip } from "../AttemptChip";
import { type Attempt, type Scoring, stateOf } from "../model";

/** Moves between attempts, and saves, submits or starts one. */
export function AttemptBar({
  attempts,
  selected,
  scoring,
  hasUnsaved,
  /** Null if there is no other attempt at all. */
  newAttempt,
  isWorking,
  isLocked,
  onSelect,
  onSave,
  onSubmit,
  onStart,
}: {
  attempts: readonly Attempt[];
  /** Undefined before the first one. */
  selected: Attempt | undefined;
  scoring: Scoring;
  hasUnsaved: boolean;
  newAttempt: "possible" | "tooEarly" | null;
  isWorking: "save" | "submit" | "start" | null;
  isLocked: boolean;
  onSelect: (id: string) => void;
  onSave: () => void;
  onSubmit: () => void;
  onStart: (fromPrevious: boolean) => void;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const index = selected ? attempts.indexOf(selected) : 0;
  const previous = attempts[index - 1];
  const next = attempts[index + 1];

  function start(fromPrevious: boolean) {
    setAnchor(null);
    onStart(fromPrevious);
  }

  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
      <div className="flex items-center gap-1 max-sm:w-full">
        <IconButton
          aria-label="Previous attempt"
          disabled={!previous || !!isWorking}
          onClick={() => onSelect(previous.id)}
        >
          <ChevronLeft />
        </IconButton>
        <div className="min-w-0 grow text-center">
          <p className="font-medium">
            Attempt {index + 1} of {Math.max(1, attempts.length)}
          </p>
          <p className="text-[13px] text-fg-muted">
            {selected?.submittedAt
              ? `Submitted ${formatDateTime(selected.submittedAt)}`
              : hasUnsaved
                ? "Not saved"
                : selected
                  ? "Saved, not submitted"
                  : "Not started"}
          </p>
        </div>
        <IconButton
          aria-label="Next attempt"
          disabled={!next || !!isWorking}
          onClick={() => onSelect(next.id)}
        >
          <ChevronRight />
        </IconButton>
      </div>
      {/* a result has its own chip below */}
      {selected && stateOf(selected) !== "graded" && (
        <AttemptChip attempt={selected} scoring={scoring} />
      )}

      <div className="ml-auto flex flex-wrap gap-2">
        {selected?.submittedAt ? (
          !next &&
          newAttempt && (
            <>
              <Button
                variant="outlined"
                startIcon={<Add />}
                endIcon={<KeyboardArrowDown />}
                aria-haspopup="menu"
                aria-expanded={!!anchor}
                loading={isWorking === "start"}
                disabled={newAttempt === "tooEarly" || isLocked}
                onClick={(event) => setAnchor(event.currentTarget)}
              >
                New attempt
              </Button>
              <Menu
                anchorEl={anchor}
                open={!!anchor}
                onClose={() => setAnchor(null)}
              >
                <MenuItem onClick={() => start(false)}>
                  Start from scratch
                </MenuItem>
                <MenuItem onClick={() => start(true)}>
                  Copy the previous one
                </MenuItem>
              </Menu>
            </>
          )
        ) : (
          <>
            <Button
              variant="outlined"
              startIcon={<SaveOutlined />}
              loading={isWorking === "save"}
              disabled={!hasUnsaved || isLocked || !!isWorking}
              onClick={onSave}
            >
              Save
            </Button>
            <Button
              variant="contained"
              endIcon={<Send />}
              loading={isWorking === "submit"}
              disabled={isLocked || !!isWorking}
              onClick={onSubmit}
            >
              Submit
            </Button>
          </>
        )}
      </div>
    </div>
  );
}
