import { RenderRichText, serializeToText } from "@/components/RichTextEditor";
import { ArrowForward, ExpandMore } from "@mui/icons-material";
import { Divider, Menu, MenuItem } from "@mui/material";
import { useId, useState } from "react";
import type { AssociationData } from "../questionData";
import type { InputProps } from "./QuestionInput";
import { QuestionText } from "./QuestionText";

/** Every left side gets a menu with the right sides; no dragging needed. */
export function AssociationInput({
  question,
  answer,
  onChange,
}: InputProps<AssociationData>) {
  const id = useId();
  const associations = answer.associations ?? {};
  const [open, setOpen] = useState<{
    left: string;
    anchor: HTMLElement;
  } | null>(null);

  function choose(left: string, right: string | null) {
    // Each right side belongs to one left side, so choosing it again moves it.
    const others = Object.entries(associations).filter(
      ([otherLeft, otherRight]) => otherLeft !== left && otherRight !== right,
    );
    onChange({
      associations: Object.fromEntries(
        right === null ? others : [...others, [left, right]],
      ),
    });
    setOpen(null);
  }

  return (
    <div role="group" aria-labelledby={id}>
      <QuestionText id={id} value={question.text} />
      <p className="mt-3 mb-2 text-sm text-fg-muted">
        Choose the match for each entry.
      </p>
      <ul className="flex flex-col gap-2">
        {question.leftSide.map((left) => {
          const right = associations[left];
          const isOpen = open?.left === left;
          return (
            <li
              key={left}
              className="grid grid-cols-1 items-center gap-2 rounded-box border border-line-strong p-3 sm:grid-cols-[1fr_auto_1fr]"
            >
              <RenderRichText value={left} />
              <ArrowForward
                fontSize="small"
                className="text-fg-subtle max-sm:hidden!"
              />
              <button
                type="button"
                aria-haspopup="menu"
                aria-expanded={isOpen}
                aria-label={
                  right
                    ? `Match for ${serializeToText(left)}: ${serializeToText(right)}. Change`
                    : `Choose the match for ${serializeToText(left)}`
                }
                onClick={(event) =>
                  setOpen({ left, anchor: event.currentTarget })
                }
                className={`flex min-h-tap w-full min-w-0 items-center gap-2 rounded-control border px-3 py-1.5 text-left ${
                  right
                    ? "border-primary bg-primary-soft"
                    : "border-line-control bg-surface text-fg-muted hover:bg-surface-hover"
                }`}
              >
                <span className="min-w-0 grow">
                  {right ? <RenderRichText value={right} /> : "Choose …"}
                </span>
                <ExpandMore fontSize="small" />
              </button>
            </li>
          );
        })}
      </ul>

      <Menu
        open={open !== null}
        anchorEl={open?.anchor}
        onClose={() => setOpen(null)}
        slotProps={{ paper: { sx: { minWidth: open?.anchor.offsetWidth } } }}
      >
        {question.rightSide.map((right) => {
          const owner = Object.keys(associations).find(
            (left) => associations[left] === right,
          );
          return (
            <MenuItem
              key={right}
              selected={owner !== undefined && owner === open?.left}
              onClick={() => open && choose(open.left, right)}
              sx={{ whiteSpace: "normal", gap: 2 }}
            >
              <RenderRichText value={right} className="grow" />
              {owner !== undefined && owner !== open?.left && (
                <span className="text-xs text-fg-subtle">used</span>
              )}
            </MenuItem>
          );
        })}
        {open && associations[open.left] && <Divider />}
        {open && associations[open.left] && (
          <MenuItem onClick={() => choose(open.left, null)}>
            Remove the match
          </MenuItem>
        )}
      </Menu>
    </div>
  );
}
