import { Skeleton } from "@mui/material";

export function WidgetSkeleton() {
  return (
    <div className="flex h-full flex-col gap-3 rounded-card border border-line-strong p-4">
      <Skeleton variant="text" width="45%" sx={{ fontSize: "1.25rem" }} />
      <Skeleton variant="rounded" sx={{ flexGrow: 1 }} />
    </div>
  );
}

/** Stands in for the widgets while the server chooses them. */
export default function WidgetsSkeleton() {
  return (
    <div
      aria-hidden
      className="mt-11 mb-6 grid h-80 gap-4 wide:h-90 lg:grid-cols-2"
    >
      <WidgetSkeleton />
      <div className="max-lg:hidden">
        <WidgetSkeleton />
      </div>
    </div>
  );
}
