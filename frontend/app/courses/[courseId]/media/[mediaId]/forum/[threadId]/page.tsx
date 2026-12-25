import { ForumGate } from "@/components/forum/ForumGate";
import ThreadDetail from "@/components/forum/thread/ThreadDetail";

export default function Thread() {
  return (
    <ForumGate>
      <ThreadDetail />
    </ForumGate>
  );
}
