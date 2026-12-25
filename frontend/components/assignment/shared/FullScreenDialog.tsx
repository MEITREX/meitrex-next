import { Close } from "@mui/icons-material";
import { Dialog, IconButton } from "@mui/material";
import { type ReactNode, useId } from "react";

/** Uses the whole screen on every device, for reading and grading. */
export function FullScreenDialog({
  title,
  subtitle,
  actions,
  children,
  onClose,
}: {
  title: string;
  subtitle?: ReactNode;
  /** Buttons in the bar at the top. */
  actions?: ReactNode;
  children: ReactNode;
  onClose: () => void;
}) {
  const titleId = useId();
  return (
    <Dialog
      open
      fullScreen
      onClose={onClose}
      aria-labelledby={titleId}
      slotProps={{ paper: { sx: { borderRadius: 0 } } }}
    >
      <header className="flex flex-none items-center gap-2 border-b border-line-strong py-2 pr-3 pl-4">
        <div className="min-w-0 grow">
          <h2 id={titleId} className="truncate text-[19px]/6 font-medium">
            {title}
          </h2>
          {subtitle && (
            <div className="truncate text-[13px] text-fg-muted">{subtitle}</div>
          )}
        </div>
        {actions}
        <IconButton aria-label="Close" onClick={onClose}>
          <Close />
        </IconButton>
      </header>
      <div className="min-h-0 grow">{children}</div>
    </Dialog>
  );
}
