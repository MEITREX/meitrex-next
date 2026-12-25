import { PageError } from "@/components/PageError";
import { LecturerUmlPage } from "@/components/uml-assignment/lecturer/LecturerUmlPage";
import { StudentUmlPage } from "@/components/uml-assignment/student/StudentUmlPage";
import { PageView, usePageView } from "@/src/currentView";
import { isUUID } from "@/src/utils";
import { useParams } from "@/src/navigation";

export default function UmlPage() {
  const [pageView] = usePageView();
  const { umlId, courseId } = useParams<{ umlId: string; courseId: string }>();

  if (!isUUID(courseId)) return <PageError message="Invalid course id." />;
  if (!isUUID(umlId)) return <PageError message="Invalid exercise id." />;

  const Page =
    pageView === PageView.Lecturer ? LecturerUmlPage : StudentUmlPage;
  return <Page courseId={courseId} assessmentId={umlId} />;
}
