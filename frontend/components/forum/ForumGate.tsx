import { usePublicSettings } from "@/src/publicSettings";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { ForumOutlined } from "@mui/icons-material";
import { type ReactNode, Suspense } from "react";
import { useForumPlace } from "./useForum";

/** Around every page of a forum: it may be switched off for the course. */
export function ForumGate({ children }: { children: ReactNode }) {
  return (
    <Suspense fallback={<LoadingState />}>
      <Gate>{children}</Gate>
    </Suspense>
  );
}

function Gate({ children }: { children: ReactNode }) {
  const { courseId } = useForumPlace();
  if (!usePublicSettings(courseId).isOn("media.forum.enabled")) {
    return (
      <EmptyState title="This course has no forum" icon={<ForumOutlined />}>
        It is switched off. Earlier posts are kept.
      </EmptyState>
    );
  }
  return children;
}
