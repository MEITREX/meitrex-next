import ForumActivity from "@/components/forum/shared/ForumActivity";
import { EmptyState } from "@/components/ui/EmptyState";
import { ForumOutlined } from "@mui/icons-material";
import type { ComponentProps } from "react";

type Entry = NonNullable<ComponentProps<typeof ForumActivity>["data"]>;

export function ForumActivityList({
  entries,
  hint,
}: {
  entries: readonly (Entry | null | undefined)[];
  /** Said when there is nothing to show. */
  hint: string;
}) {
  const shown = entries.filter((entry) => entry != null);
  if (shown.length === 0) {
    return (
      <EmptyState title="No forum activity yet" icon={<ForumOutlined />}>
        {hint}
      </EmptyState>
    );
  }
  return (
    <div className="max-w-3xl">
      {shown.map((entry) => (
        <ForumActivity
          key={entry.post?.id ?? entry.thread.id}
          data={entry}
          displayCourseName
        />
      ))}
    </div>
  );
}
