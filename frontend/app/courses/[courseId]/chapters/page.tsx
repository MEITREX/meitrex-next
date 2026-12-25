import { useCourseData } from "@/components/courses/context/CourseDataContext";
import LecturerOverview from "@/components/courses/lecturer/LecturerOverview";
import { StudentChapterList } from "@/components/courses/student/StudentChapterList";
import { useStudentChapters } from "@/components/courses/student/useStudentChapters";
import { Suggestion } from "@/components/Suggestion";
import { ContentGrid } from "@/components/courses/shared/StageItem";
import { PageView, usePageView } from "@/src/currentView";
import { Repeat } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link } from "@/src/navigation";

export default function ChaptersPage() {
  const [pageView] = usePageView();
  return pageView === PageView.Student ? <Chapters /> : <LecturerOverview />;
}

function Chapters() {
  const courseId = useCourseData().coursesByIds[0].id;
  const data = useStudentChapters(courseId);

  return (
    <div className="flex flex-col gap-8">
      <section className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-[19px]/6 font-medium">Up next</h2>
          <Button
            component={Link}
            href={`/courses/${courseId}/flashcards/due`}
            startIcon={<Repeat />}
          >
            Repeat learned flashcards
          </Button>
        </div>
        {data.suggestions.length === 0 ? (
          <p className="text-fg-muted">
            You are all set. There is nothing new to learn or repeat.
          </p>
        ) : (
          <ContentGrid>
            {data.suggestions.map((suggestion) => (
              <Suggestion
                key={suggestion.content.id}
                courseId={courseId}
                _suggestion={suggestion}
              />
            ))}
          </ContentGrid>
        )}
      </section>
      <StudentChapterList courseId={courseId} data={data} />
    </div>
  );
}
