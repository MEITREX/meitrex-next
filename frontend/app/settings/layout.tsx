import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { LoadingState } from "@/components/ui/LoadingState";
import { NavTabs } from "@/components/ui/NavTabs";
import { PageHeader } from "@/components/ui/PageHeader";
import { type ReactNode, Suspense } from "react";

export default function SettingsLayout({ children }: { children: ReactNode }) {
  const { available } = useFeatures();

  return (
    <main>
      <PageHeader inLayout title="Settings" />
      <NavTabs
        label="Settings"
        tabs={[
          { label: "Notifications", href: "/settings/notification" },
          ...(available
            ? [{ label: "Gamification", href: "/settings/gamification" }]
            : []),
          { label: "Nickname", href: "/settings/nickname" },
          { label: "Your data", href: "/settings/data" },
        ]}
      />
      <div className="pt-5">
        <Suspense fallback={<LoadingState />}>{children}</Suspense>
      </div>
    </main>
  );
}
