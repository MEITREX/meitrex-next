import { EmptyState } from "@/components/ui/EmptyState";
import { PageView, usePageView } from "@/src/currentView";
import { Button } from "@mui/material";
import type { ReactNode } from "react";

/**
 * For tabs with the progress of one student. In the lecturer view they would
 * show the zeros of the lecturer, so it leads to the student view instead.
 */
export function StudentOnly({
  title,
  children,
}: {
  title: string;
  children: ReactNode;
}) {
  const [pageView, setPageView] = usePageView();
  if (pageView === PageView.Student) return children;
  return (
    <EmptyState
      title={title}
      action={
        <Button
          variant="contained"
          onClick={() => setPageView(PageView.Student)}
        >
          Switch to student view
        </Button>
      }
    >
      Every student sees only their own values here. In the student view you see
      yours.
    </EmptyState>
  );
}
