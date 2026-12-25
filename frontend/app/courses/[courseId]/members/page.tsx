import { MembersPage } from "@/components/courses/members/MembersPage";
import { useCourseRights } from "@/components/courses/shared/useCourseRights";
import { EmptyState } from "@/components/ui/EmptyState";
import { LockOutlined } from "@mui/icons-material";
import { useParams } from "@/src/navigation";

export default function CourseMembersPage() {
  const { courseId } = useParams<{ courseId: string }>();
  const { canEdit, canSeeMembers } = useCourseRights(courseId);

  if (!canSeeMembers) {
    return (
      <EmptyState title="No access" icon={<LockOutlined />}>
        Only tutors and administrators of the course can see its members.
      </EmptyState>
    );
  }
  return <MembersPage courseId={courseId} canEdit={canEdit} />;
}
