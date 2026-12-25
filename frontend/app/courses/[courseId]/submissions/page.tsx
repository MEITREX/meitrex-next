import { SubmissionsOverview } from "@/components/submissions/SubmissionsOverview";
import { useParams } from "@/src/navigation";

export default function SubmissionsPage() {
  const { courseId } = useParams<{ courseId: string }>();
  return <SubmissionsOverview courseId={courseId} />;
}
