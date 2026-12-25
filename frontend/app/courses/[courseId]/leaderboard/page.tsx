import { FeatureRoute } from "@/components/gamification-guard/FeatureRoute";
import CourseLeaderboard from "@/components/leaderboard/CourseLeaderboard";
import { useParams } from "@/src/navigation";

export default function LeaderboardPage() {
  const { courseId } = useParams<{ courseId: string }>();

  return (
    <FeatureRoute feature="leaderboards" courseId={courseId}>
      <CourseLeaderboard courseId={courseId} />
    </FeatureRoute>
  );
}
