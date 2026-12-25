import { ErrorOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";

export function ErrorState({
  message,
  title = "Something went wrong",
  onRetry,
}: {
  message: string;
  title?: string;
  onRetry?: () => void;
}) {
  return (
    <div
      role="alert"
      className="flex flex-col items-center gap-1 rounded-card bg-error-soft px-4 py-10 text-center text-fg"
    >
      <ErrorOutlined color="error" />
      <h3 className="text-base font-medium">{title}</h3>
      <p className="max-w-prose wrap-anywhere">{message}</p>
      {onRetry && (
        <Button variant="contained" onClick={onRetry} sx={{ mt: 1.5 }}>
          Try again
        </Button>
      )}
    </div>
  );
}
