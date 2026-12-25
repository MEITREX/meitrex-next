import { AppDialog } from "@/components/ui/AppDialog";
import { Button } from "@mui/material";

export function ConfirmationDialog({
  open,
  title,
  message,
  confirmText = "Confirm",
  cancelText = "Cancel",
  onConfirm,
  onCancel,
  onExited,
  severity = "info",
}: {
  open: boolean;
  title: string;
  message: string;
  confirmText?: string;
  cancelText?: string;
  onConfirm: () => void;
  onCancel: () => void;
  onExited?: () => void;
  /** "error" for actions that delete something */
  severity?: "error" | "info";
}) {
  return (
    <AppDialog
      open={open}
      title={title}
      onClose={onCancel}
      onExited={onExited}
      compact
      actions={
        <>
          <Button variant="outlined" color="inherit" onClick={onCancel}>
            {cancelText}
          </Button>
          <Button
            variant="contained"
            color={severity === "error" ? "error" : "primary"}
            onClick={onConfirm}
            autoFocus
          >
            {confirmText}
          </Button>
        </>
      }
    >
      <p>{message}</p>
    </AppDialog>
  );
}
