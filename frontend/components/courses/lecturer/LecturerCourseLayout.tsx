import type { LecturerCourseLayoutCourseIdQuery } from "@/__generated__/LecturerCourseLayoutCourseIdQuery.graphql";
import { CourseDataProvider } from "@/components/courses/context/CourseDataContext";
import { AboutCourse } from "@/components/courses/shared/AboutCourse";
import { CourseDescription } from "@/components/courses/shared/CourseDescription";
import { courseTerm } from "@/components/courses/shared/courseTerm";
import { CourseAccess } from "@/components/courses/shared/CourseAccess";
import { isCoursePage } from "@/components/courses/shared/isCoursePage";
import { PageError } from "@/components/PageError";
import { LoadingState } from "@/components/ui/LoadingState";
import { PageHeader } from "@/components/ui/PageHeader";
import { useParams, usePathname } from "@/src/navigation";
import { useIsWide } from "@/src/useIsWide";
import { type ReactNode, Suspense } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { LecturerCourseNavigation } from "./LecturerCourseNavigation";

export default function LecturerCourseLayout({
  children,
}: {
  children: ReactNode;
}) {
  const { courseId } = useParams<{ courseId: string }>();
  return (
    <CourseAccess courseId={courseId} forStaff>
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
  const data = useLazyLoadQuery<LecturerCourseLayoutCourseIdQuery>(
    graphql`
      query LecturerCourseLayoutCourseIdQuery($courseId: UUID!) {
        currentUserInfo {
          id
          realmRoles
          courseMemberships {
            role
            course {
              id
            }
          }
        }
        coursesByIds(ids: [$courseId]) {
          id
          title
          description
          startDate
          startYear
          yearDivision
        }
      }
    `,
    { courseId },
  );
  const isWide = useIsWide();
  const course = data.coursesByIds[0];
  if (!course) {
    return <PageError message="No course found with given id." />;
  }
  const isOverview = pathname === `/courses/${courseId}`;

  return (
    <CourseDataProvider value={data}>
      {isCoursePage(pathname) ? (
        <main>
          <PageHeader
            title={course.title}
            subtitle={courseTerm(course)}
            back={{ href: "/courses", label: "Courses" }}
            inLayout
          />
          {isOverview && isWide && (
            <CourseDescription text={course.description} />
          )}
          <LecturerCourseNavigation courseId={courseId} />
          <div className="mt-5">
            <Suspense fallback={<LoadingState />}>
              {children}
              {isOverview && !isWide && (
                <AboutCourse text={course.description} />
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
