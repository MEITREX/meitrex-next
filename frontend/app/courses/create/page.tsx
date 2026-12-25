import { useSettingsAccess } from "@/components/admin-settings/useSettingsAccess";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { LockOutlined } from "@mui/icons-material";
import NewCourse from "./lecturer";

export default function CreateCoursePage() {
  const { canCreateCourses } = useSettingsAccess();
  if (canCreateCourses) return <NewCourse />;

  return (
    <main>
      <PageHeader
        title="Create course"
        back={{ href: "/courses", label: "Courses" }}
      />
      <EmptyState title="No access" icon={<LockOutlined />}>
        Only lecturers can create courses. If you need this right, ask an
        administrator.
      </EmptyState>
    </main>
  );
}
