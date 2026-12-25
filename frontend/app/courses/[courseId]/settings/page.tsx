import { SettingsEditor } from "@/components/admin-settings/SettingsEditor";
import { useSettingsAccess } from "@/components/admin-settings/useSettingsAccess";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { useIsWide } from "@/src/useIsWide";
import { LockOutlined } from "@mui/icons-material";
import { useParams } from "@/src/navigation";

export default function CourseSettingsPage() {
  const { courseId } = useParams<{ courseId: string }>();
  const { canAdministrate } = useSettingsAccess();
  const isWide = useIsWide();

  return (
    <>
      {isWide ? (
        // The layout shows the title of the course above.
        <h2 className="mb-1 text-[19px]/6 font-medium">Course settings</h2>
      ) : (
        <PageHeader
          title="Course settings"
          back={{ href: `/courses/${courseId}`, label: "the course" }}
        />
      )}
      {canAdministrate(courseId) ? (
        <>
          <p className="mb-4 max-w-prose text-fg-muted">
            What this course does differently. Everything else follows the
            settings of the installation, also when they change.
          </p>
          <SettingsEditor key={courseId} courseId={courseId} />
        </>
      ) : (
        <EmptyState title="No access" icon={<LockOutlined />}>
          Only administrators of this course can change its settings.
        </EmptyState>
      )}
    </>
  );
}
