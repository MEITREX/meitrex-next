import { PermMediaOutlined } from "@mui/icons-material";
import type { ReactNode } from "react";
import type { ThreadSummary } from "../api/ForumApi";
import { useForumPlace } from "../useForum";

const chipClasses =
  "inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap";

function Chip({ colors, children }: { colors: string; children: ReactNode }) {
  return <span className={`${chipClasses} ${colors}`}>{children}</span>;
}

/** Kind of a thread, whether it is answered, and whether it has a content. */
export function ThreadChips({ thread }: { thread: ThreadSummary }) {
  const { contentId } = useForumPlace();
  return (
    <span className="flex flex-wrap gap-1.5">
      {thread.__typename === "InfoThread" ? (
        <Chip colors="bg-primary-soft text-primary">Information</Chip>
      ) : thread.selectedAnswer ? (
        <Chip colors="bg-success-soft text-success">Answered</Chip>
      ) : (
        <Chip colors="bg-warning-soft text-warning">Open question</Chip>
      )}
      {thread.threadContentReference && !contentId && (
        <Chip colors="bg-media-soft text-media">
          <PermMediaOutlined aria-hidden sx={{ fontSize: 14 }} />
          About a content
        </Chip>
      )}
    </span>
  );
}
