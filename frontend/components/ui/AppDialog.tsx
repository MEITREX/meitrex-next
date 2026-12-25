import { Close } from "@mui/icons-material";
import {
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  IconButton,
} from "@mui/material";
import { type ReactNode, useId } from "react";

/**
 * Dialog with title bar, scrolling content and a button row. It fills the
 * screen on phones; pass `compact` for short questions that should not.
 */
export function AppDialog({
  open,
  title,
  children,
  actions,
  onClose,
  onExited,
  size = "sm",
  compact = false,
}: {
  open: boolean;
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  onClose: () => void;
  /** Called when the dialog has disappeared and given back the focus. */
  onExited?: () => void;
  size?: "xs" | "sm" | "md" | "lg";
  compact?: boolean;
}) {
  const titleId = useId();

  return (
    <Dialog
      open={open}
      onClose={onClose}
      fullWidth
      maxWidth={size}
      aria-labelledby={titleId}
      slotProps={{
        transition: { onExited },
        paper: { "data-compact": compact || undefined } as object,
      }}
    >
      <div className="flex items-center gap-2 pr-3">
        <DialogTitle
          id={titleId}
          sx={{ flex: "1 1 0", minWidth: 0, overflowWrap: "anywhere" }}
        >
          {title}
        </DialogTitle>
        {!compact && (
          <IconButton aria-label="Close" onClick={onClose}>
            <Close />
          </IconButton>
        )}
      </div>
      <DialogContent className="relative">{children}</DialogContent>
      {actions && <DialogActions>{actions}</DialogActions>}
    </Dialog>
  );
}
