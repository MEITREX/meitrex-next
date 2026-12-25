import { useCourseRights } from "@/components/courses/shared/useCourseRights";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageView, usePageView } from "@/src/currentView";
import { LockOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import type { ReactNode } from "react";

/**
 * For pages of the lecturer view, the counterpart of `StudentOnly`. Tutors who
 * follow a link in the student view get there with one click.
 */
export function StaffOnly({
  courseId,
  title,
  noAccess,
  children,
}: {
  courseId: string;
  title: string;
  /** Tells students where to look instead. */
  noAccess: string;
  children: ReactNode;
}) {
  const [pageView, setPageView] = usePageView();
  const { canSeeMembers: isStaff } = useCourseRights(courseId);

  if (!isStaff) {
    return (
      <EmptyState title="Only for tutors" icon={<LockOutlined />}>
        {noAccess}
      </EmptyState>
    );
  }
  if (pageView === PageView.Lecturer) return children;
  return (
    <EmptyState
      title={title}
      action={
        <Button
          variant="contained"
          onClick={() => setPageView(PageView.Lecturer)}
        >
          Switch to lecturer view
        </Button>
      }
    >
      You may open this page, but only in the lecturer view.
    </EmptyState>
  );
}
