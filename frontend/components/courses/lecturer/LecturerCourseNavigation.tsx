import { useCourseRights } from "@/components/courses/shared/useCourseRights";
import { usePublicSettings } from "@/src/publicSettings";
import { NavTabs } from "@/components/ui/NavTabs";

export function LecturerCourseNavigation({ courseId }: { courseId: string }) {
  const { canEdit, canSeeMembers } = useCourseRights(courseId);
  const { isOn } = usePublicSettings(courseId);
  const base = `/courses/${courseId}`;
  return (
    <NavTabs
      label="Course"
      tabs={[
        { label: "Overview", href: base },
        ...(isOn("media.forum.enabled")
          ? [{ label: "Forum", href: `${base}/forum` }]
          : []),
        { label: "Submissions", href: `${base}/submissions` },
        ...(canSeeMembers
          ? [{ label: "Members", href: `${base}/members` }]
          : []),
        ...(canEdit ? [{ label: "Settings", href: `${base}/settings` }] : []),
      ]}
    />
  );
}
