import { PageView, usePageView } from "@/src/currentView";
import StudentDueFlashcards from "./student";
import { useParams } from "@/src/navigation";
import { isUUID } from "@/src/utils";
import { PageError } from "@/components/PageError";
import { StudentOnly } from "@/components/courses/shared/StudentOnly";
import { PageHeader } from "@/components/ui/PageHeader";

export default function CoursePage() {
  const [pageView, _] = usePageView();
  const { courseId } = useParams<{ courseId: string }>();

  if (!isUUID(courseId)) {
    return <PageError message="Invalid course id." />;
  }

  switch (pageView) {
    case PageView.Student:
      return <StudentDueFlashcards />;
    case PageView.Lecturer:
      return (
        <main>
          <PageHeader
            title="Due flashcards"
            back={{ href: `/courses/${courseId}`, label: "Course" }}
          />
          <StudentOnly title="Due flashcards">{null}</StudentOnly>
        </main>
      );
  }
}
