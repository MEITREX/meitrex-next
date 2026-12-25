import { InboxOutlined } from "@mui/icons-material";
import type { ReactNode } from "react";

/** Shown in place of a list or page that has nothing to show yet. */
export function EmptyState({
  title,
  children,
  icon = <InboxOutlined />,
  action,
}: {
  title: string;
  /** One sentence on what will appear here or what to do next. */
  children?: ReactNode;
  icon?: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div className="flex flex-col items-center gap-1 rounded-card bg-surface-muted px-4 py-10 text-center">
      <span className="text-fg-muted">{icon}</span>
      <h3 className="text-base font-medium">{title}</h3>
      {children && <div className="max-w-prose text-fg-muted">{children}</div>}
      {action && <div className="mt-3">{action}</div>}
    </div>
  );
}
