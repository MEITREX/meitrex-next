import { CircularProgress } from "@mui/material";

export function LoadingState({ label = "Loading" }: { label?: string }) {
  return (
    <div
      role="status"
      className="flex h-full min-h-48 w-full flex-col items-center justify-center gap-3 text-fg-muted"
    >
      <CircularProgress aria-hidden />
      {label}
    </div>
  );
}
