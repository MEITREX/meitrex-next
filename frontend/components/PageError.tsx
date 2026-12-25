import { ErrorState } from "./ui/ErrorState";
import { PageHeader } from "./ui/PageHeader";

export function PageError({
  message,
  title,
  onRetry,
}: {
  message: string;
  title?: string;
  onRetry?: () => void;
}) {
  return (
    <main>
      <PageHeader title={title ?? "Unexpected error"} back />
      <ErrorState message={message} onRetry={onRetry} />
    </main>
  );
}
