import { AiStatus } from "@/components/admin-settings/AiStatus";
import { SettingsEditor } from "@/components/admin-settings/SettingsEditor";

export default function AdminSettingsPage() {
  return (
    <div className="flex flex-col gap-3">
      <SettingsEditor />
      <div className="max-w-4xl">
        <AiStatus />
      </div>
    </div>
  );
}
