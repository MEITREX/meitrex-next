import { useSettingsAccess } from "@/components/admin-settings/useSettingsAccess";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { NavTabs } from "@/components/ui/NavTabs";
import { PageHeader } from "@/components/ui/PageHeader";
import { LockOutlined } from "@mui/icons-material";
import { type ReactNode, Suspense } from "react";

export default function AdminLayout({ children }: { children: ReactNode }) {
  const { isSuperUser } = useSettingsAccess();

  return (
    <main>
      <PageHeader inLayout title="Administration" />
      {isSuperUser ? (
        <>
          <NavTabs
            label="Administration"
            tabs={[
              { label: "Settings", href: "/admin/settings" },
              { label: "Users", href: "/admin/users" },
            ]}
          />
          <div className="pt-5">
            <Suspense fallback={<LoadingState />}>{children}</Suspense>
          </div>
        </>
      ) : (
        <EmptyState title="No access" icon={<LockOutlined />}>
          Only administrators of the installation can open these pages.
        </EmptyState>
      )}
    </main>
  );
}
