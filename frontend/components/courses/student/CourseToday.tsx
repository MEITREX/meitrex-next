import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { NextUp } from "./NextUp";
import { QuestSummary } from "./QuestSummary";
import { useStudentChapters } from "./useStudentChapters";

/** What to do next and the quests of the day, above the tabs of a course. */
export function CourseToday({ courseId }: { courseId: string }) {
  const data = useStudentChapters(courseId);
  const { quests } = useFeatures(courseId);
  const nextUp = <NextUp courseId={courseId} data={data} />;

  return (
    <div className="mb-4 flex flex-col gap-4">
      {quests && data.dailyQuests.quests.length > 0 ? (
        <QuestSummary dailyQuests={data.dailyQuests}>{nextUp}</QuestSummary>
      ) : (
        nextUp
      )}
    </div>
  );
}
