import {
  DeleteOutlined,
  KeyboardArrowDown,
  KeyboardArrowUp,
} from "@mui/icons-material";
import { IconButton } from "@mui/material";
import type { ReactNode } from "react";

/** One entry of a list in a form, with buttons to move and to remove it. */
export function ListEntry({
  title,
  children,
  onMoveUp,
  onMoveDown,
  onRemove,
}: {
  title: string;
  children: ReactNode;
  /** Undefined for the first entry. */
  onMoveUp?: () => void;
  /** Undefined for the last entry. */
  onMoveDown?: () => void;
  onRemove: () => void;
}) {
  return (
    <section
      aria-label={title}
      className="flex w-full flex-col items-start gap-3 rounded-box border border-line-strong p-3"
    >
      <div className="flex w-full items-center">
        <h3 className="grow font-medium">{title}</h3>
        <IconButton
          aria-label={`Move ${title} up`}
          disabled={!onMoveUp}
          onClick={onMoveUp}
        >
          <KeyboardArrowUp />
        </IconButton>
        <IconButton
          aria-label={`Move ${title} down`}
          disabled={!onMoveDown}
          onClick={onMoveDown}
        >
          <KeyboardArrowDown />
        </IconButton>
        <IconButton aria-label={`Remove ${title}`} onClick={onRemove}>
          <DeleteOutlined />
        </IconButton>
      </div>
      {children}
    </section>
  );
}

/** The props of `ListEntry` that change the list. */
export function listControls<T>(
  list: T[],
  index: number,
  onChange: (list: T[]) => void,
) {
  const swapWith = (other: number) => () => {
    const next = [...list];
    [next[index], next[other]] = [next[other], next[index]];
    onChange(next);
  };
  return {
    onMoveUp: index > 0 ? swapWith(index - 1) : undefined,
    onMoveDown: index < list.length - 1 ? swapWith(index + 1) : undefined,
    onRemove: () => onChange(list.filter((_, i) => i !== index)),
  };
}
