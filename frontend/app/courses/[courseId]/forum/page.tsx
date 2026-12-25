import { ForumGate } from "@/components/forum/ForumGate";
import ForumOverview from "@/components/forum/ForumOverview";

export default function Forum() {
  return (
    <ForumGate>
      <ForumOverview />
    </ForumGate>
  );
}
