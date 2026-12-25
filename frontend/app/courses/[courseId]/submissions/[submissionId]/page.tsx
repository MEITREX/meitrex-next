import { PageError } from "@/components/PageError";
import { LecturerSubmissionPage } from "@/components/submissions/LecturerSubmissionPage";
import { StudentSubmissionPage } from "@/components/submissions/StudentSubmissionPage";
import { PageView, usePageView } from "@/src/currentView";
import { isUUID } from "@/src/utils";
import { useParams } from "@/src/navigation";

export default function SubmissionPage() {
  const [pageView] = usePageView();
  const { submissionId, courseId } = useParams<{
    submissionId: string;
    courseId: string;
  }>();

  if (!isUUID(courseId)) return <PageError message="Invalid course id." />;
  if (!isUUID(submissionId)) {
    return <PageError message="Invalid submission id." />;
  }

  const Page =
    pageView === PageView.Lecturer
      ? LecturerSubmissionPage
      : StudentSubmissionPage;
  return <Page courseId={courseId} assessmentId={submissionId} />;
}
