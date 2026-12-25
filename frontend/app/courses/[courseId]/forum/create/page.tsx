import { ForumGate } from "@/components/forum/ForumGate";
import ThreadForm from "@/components/forum/thread/ThreadForm";

export default function CreateThread() {
  return (
    <ForumGate>
      <ThreadForm />
    </ForumGate>
  );
}
