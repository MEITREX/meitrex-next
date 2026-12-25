import { Alert, Button } from "@mui/material";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";

/**
 * For pages with several forms below each other: all have the same columns, a
 * line above every form, and
 * fields never get wider than a phone.
 */
export const FORM_PAGE =
  "[&_.w-96]:max-w-full sm:[&_.grid.gap-3]:w-full sm:[&_.grid.gap-3]:grid-cols-[12.5rem_minmax(0,1fr)] [&_:not(:first-child).grid.gap-3]:border-t [&_:not(:first-child).grid.gap-3]:border-line [&_:not(:first-child).grid.gap-3]:pt-4";

/** What went wrong or is missing, and the buttons at the end of a form. */
export function SaveBar({
  label,
  problem,
  error,
  isSaving,
  cancelHref,
  cancelLabel = "Cancel",
  onSave,
}: {
  label: string;
  /** What has to be entered before saving. */
  problem: string | null;
  error: ReactNode;
  isSaving: boolean;
  cancelHref: string;
  cancelLabel?: string;
  onSave: () => void;
}) {
  return (
    <div className="sticky bottom-0 z-10 flex wide:-bottom-6 flex-col gap-3 border-t border-line bg-surface py-3">
      {error && <Alert severity="error">{error}</Alert>}
      <div className="flex flex-wrap items-center gap-2">
        <Button
          variant="contained"
          loading={isSaving}
          disabled={!!problem}
          onClick={onSave}
        >
          {label}
        </Button>
        <Button component={Link} href={cancelHref} color="inherit">
          {cancelLabel}
        </Button>
        {problem && <p className="text-sm text-fg-muted">{problem}</p>}
      </div>
    </div>
  );
}
