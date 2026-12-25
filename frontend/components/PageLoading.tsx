import { Skeleton } from "@mui/material";

/**
 * Outline of a page while its code or data load. It appears a moment late, so
 * that fast pages do not flicker. `hasTitle` is false below the title and tabs
 * of a layout.
 */
export function PageLoading({ hasTitle = true }: { hasTitle?: boolean }) {
  return (
    <div role="status" className="appear-late">
      <span className="sr-only">Loading</span>
      <div aria-hidden className="flex flex-col gap-4">
        {hasTitle && (
          <Skeleton
            variant="rounded"
            height={40}
            className="mb-2 w-2/5 max-wide:hidden"
          />
        )}
        <Skeleton variant="rounded" height={96} />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Skeleton variant="rounded" height={160} />
          <Skeleton variant="rounded" height={160} />
        </div>
      </div>
    </div>
  );
}
