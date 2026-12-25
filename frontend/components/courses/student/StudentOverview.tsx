import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import WidgetsOverview from "@/components/widgets/WidgetsOverview";
import { useCourseData } from "../context/CourseDataContext";
import { StudentChapterList } from "./StudentChapterList";
import { useStudentChapters } from "./useStudentChapters";

export default function StudentOverview() {
  const { coursesByIds, currentUserInfo } = useCourseData();
  const courseId = coursesByIds[0].id;
  const data = useStudentChapters(courseId);

  return (
    <div className="flex flex-col gap-8">
      <StudentChapterList courseId={courseId} data={data} />
      <GamificationGuard courseId={courseId}>
        <WidgetsOverview userId={currentUserInfo.id} courseId={courseId} />
      </GamificationGuard>
    </div>
  );
}
