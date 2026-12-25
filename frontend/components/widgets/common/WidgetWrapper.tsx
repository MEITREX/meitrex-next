import type { WidgetsOverviewQuery } from "@/__generated__/WidgetsOverviewQuery.graphql";
import { Button } from "@mui/material";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";

/** What every widget gets. */
export type WidgetProps = {
  userId: string;
  courseId: string;
  publicSettings: WidgetsOverviewQuery["response"]["publicSettings"];
  /** Asks how often the user wants to see the widget. */
  feedback?: ReactNode;
};

/** Frame of a widget: title, link to the full page, scrolling content. */
export default function WidgetWrapper({
  title,
  linkHref,
  linkLabel,
  onButtonClick,
  feedback,
  children,
}: {
  title: string;
  linkHref?: string;
  linkLabel?: string;
  /** Instead of a link. */
  onButtonClick?: () => void;
  feedback?: ReactNode;
  children: ReactNode;
}) {
  return (
    <section
      aria-label={title}
      className="flex h-full flex-col rounded-card border border-line-strong bg-surface"
    >
      <div className="flex min-h-13 flex-none items-center justify-between gap-2 pr-2 pl-4">
        <h2 className="min-w-0 truncate text-base font-medium">{title}</h2>
        {onButtonClick ? (
          <Button size="small" onClick={onButtonClick} sx={{ flex: "none" }}>
            {linkLabel}
          </Button>
        ) : (
          linkHref && (
            <Button
              size="small"
              component={Link}
              href={linkHref}
              sx={{ flex: "none" }}
            >
              {linkLabel}
            </Button>
          )
        )}
      </div>
      {feedback}
      <div className="thin-scrollbar min-h-0 grow overflow-y-auto px-4 pb-4">
        {children}
      </div>
    </section>
  );
}

/** Shown when a widget has nothing to show. */
export function WidgetMessage({ children }: { children: ReactNode }) {
  return (
    <p className="flex h-full items-center justify-center text-center text-fg-muted">
      {children}
    </p>
  );
}
