import { StudentOnly } from "@/components/courses/shared/StudentOnly";
import { ScoreStatistics } from "@/components/courses/statistics/ScoreStatistics";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { EmptyState } from "@/components/ui/EmptyState";
import { useParams } from "@/src/navigation";

export default function CourseStatisticsPage() {
  const { courseId } = useParams<{ courseId: string }>();
  const { rewardScores } = useFeatures(courseId);

  return (
    <StudentOnly title="Statistics">
      {rewardScores ? (
        <ScoreStatistics courseId={courseId} />
      ) : (
        <EmptyState title="Statistics are switched off">
          This course doesn&apos;t use reward scores.
        </EmptyState>
      )}
    </StudentOnly>
  );
}
