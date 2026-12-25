import { PageView, usePageView } from "@/src/currentView";
import LecturerPage from "./lecturer";
import StudentPage from "./student";

export default function DashboardPage() {
  const [pageView] = usePageView();
  return pageView === PageView.Lecturer ? <LecturerPage /> : <StudentPage />;
}
