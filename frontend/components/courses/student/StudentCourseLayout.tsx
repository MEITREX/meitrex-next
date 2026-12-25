import type { StudentCourseLayoutCourseIdQuery } from "@/__generated__/StudentCourseLayoutCourseIdQuery.graphql";
import { CourseDataProvider } from "@/components/courses/context/CourseDataContext";
import { AboutCourse } from "@/components/courses/shared/AboutCourse";
import { CourseAccess } from "@/components/courses/shared/CourseAccess";
import { CourseDescription } from "@/components/courses/shared/CourseDescription";
import { courseTerm } from "@/components/courses/shared/courseTerm";
import { isCoursePage } from "@/components/courses/shared/isCoursePage";
import { useCourseRights } from "@/components/courses/shared/useCourseRights";
import { PageError } from "@/components/PageError";
import { LoadingState } from "@/components/ui/LoadingState";
import { PageHeader } from "@/components/ui/PageHeader";
import { useParams, usePathname } from "@/src/navigation";
import { useIsWide } from "@/src/useIsWide";
import { type ReactNode, Suspense } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { CourseEvents } from "./CourseEvents";
import { CourseToday } from "./CourseToday";
import { LeaveCourseButton } from "./LeaveCourseButton";
import { StudentCourseNavigation } from "./StudentCourseNavigation";

export default function StudentCourseLayout({
  children,
}: {
  children: ReactNode;
}) {
  const { courseId } = useParams<{ courseId: string }>();
  return (
    <CourseAccess courseId={courseId}>
      <CourseLayout courseId={courseId}>{children}</CourseLayout>
    </CourseAccess>
  );
}

function CourseLayout({
  courseId,
  children,
}: {
  courseId: string;
  children: ReactNode;
}) {
  const pathname = usePathname();
  const data = useLazyLoadQuery<StudentCourseLayoutCourseIdQuery>(
    graphql`
      query StudentCourseLayoutCourseIdQuery($id: UUID!) {
        currentUserInfo {
          id
        }
        coursesByIds(ids: [$id]) {
          id
          title
          description
          startDate
          startYear
          yearDivision
        }
      }
    `,
    { id: courseId },
  );
  const isWide = useIsWide();
  const { isMember } = useCourseRights(courseId);
  const course = data.coursesByIds[0];
  if (!course) {
    return <PageError message="No course found with given id." />;
  }
  const userId = data.currentUserInfo.id;
  const isOverview = pathname === `/courses/${courseId}`;
  // Super users can open every course.
  const leaveButton = isMember && (
    <LeaveCourseButton courseId={courseId} userId={userId} />
  );

  return (
    <CourseDataProvider value={data}>
      <CourseEvents courseId={courseId} userId={userId} />
      {isCoursePage(pathname) ? (
        <main>
          <PageHeader
            title={course.title}
            subtitle={courseTerm(course)}
            back={{ href: "/courses", label: "Courses" }}
            inLayout
            actions={isWide && leaveButton}
          />
          {isOverview && isWide && (
            <CourseDescription text={course.description} />
          )}
          {isOverview && (
            <Suspense
              fallback={
                <div className="mb-4 h-21 rounded-card bg-surface-muted" />
              }
            >
              <CourseToday courseId={courseId} />
            </Suspense>
          )}
          <StudentCourseNavigation courseId={courseId} />
          <div className="mt-5">
            <Suspense fallback={<LoadingState />}>
              {children}
              {isOverview && !isWide && (
                <AboutCourse text={course.description}>
                  {leaveButton}
                </AboutCourse>
              )}
            </Suspense>
          </div>
        </main>
      ) : (
        children
      )}
    </CourseDataProvider>
  );
}
