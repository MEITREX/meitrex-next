import type { ThreadSummary } from "../api/ForumApi";
import { AuthorsProvider } from "../authors/AuthorsProvider";
import ThreadItem from "./ThreadItem";

export default function ThreadList({
  threads,
}: {
  threads: readonly ThreadSummary[];
}) {
  return (
    <AuthorsProvider
      authors={threads.map(({ creatorId, anonymous }) => ({
        id: creatorId,
        anonymous,
      }))}
    >
      <ul className="flex flex-col gap-3">
        {threads.map((thread) => (
          <ThreadItem key={thread.id} thread={thread} />
        ))}
      </ul>
    </AuthorsProvider>
  );
}
