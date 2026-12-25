import type { CourseAccessQuery } from "@/__generated__/CourseAccessQuery.graphql";
import { useJoinCourse } from "@/app/courses/useJoinCourse";
import { formatDay, isPast } from "@/components/courses/shared/dates";
import { PageView, usePageView } from "@/src/currentView";
import { usePublicSettings } from "@/src/publicSettings";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { LockOutlined, SchoolOutlined } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

/**
 * Shows the course only to those who may open it. Others get to know why not,
 * and can join if they followed an invitation.
 */
export function CourseAccess({
  courseId,
  forStaff = false,
  children,
}: {
  courseId: string;
  /** The children are for tutors and administrators only. */
  forStaff?: boolean;
  children: ReactNode;
}) {
  const [, setPageView] = usePageView();
  const { coursesByIds, currentUserInfo } = useLazyLoadQuery<CourseAccessQuery>(
    graphql`
      query CourseAccessQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          title
          description
          published
          startDate
          endDate
        }
        currentUserInfo {
          id
          realmRoles
          courseMemberships {
            courseId
            role
            course {
              id
            }
          }
        }
      }
    `,
    { courseId },
  );
  const course = coursesByIds[0];
  const role = currentUserInfo.courseMemberships.find(
    (membership) => membership.courseId === courseId,
  )?.role;
  const isStaff =
    currentUserInfo.realmRoles.includes("SUPER_USER") ||
    role === "TUTOR" ||
    role === "ADMINISTRATOR";

  if (!course || isStaff) return children;
  if (!role) {
    return (
      <JoinCourse
        courseId={courseId}
        title={course.title}
        description={course.description}
        userId={currentUserInfo.id}
      />
    );
  }

  if (forStaff) {
    return (
      <main>
        <PageHeader
          title={course.title}
          back={{ href: "/courses", label: "Courses" }}
        />
        <EmptyState
          title="You are a student in this course"
          icon={<SchoolOutlined />}
          action={
            <Button
              variant="contained"
              onClick={() => setPageView(PageView.Student)}
            >
              Switch to student view
            </Button>
          }
        >
          The lecturer view is only for its tutors and administrators.
        </EmptyState>
      </main>
    );
  }

  const closed = !course.published
    ? "Your lecturers have not published this course yet."
    : !isPast(course.startDate)
      ? `This course starts on ${formatDay(course.startDate)}.`
      : isPast(course.endDate)
        ? `This course ended on ${formatDay(course.endDate)}.`
        : null;
  if (!closed) return children;
  return (
    <main>
      <PageHeader
        title={course.title}
        back={{ href: "/courses", label: "Courses" }}
      />
      <EmptyState title="The course is closed" icon={<LockOutlined />}>
        {closed}
      </EmptyState>
    </main>
  );
}

function JoinCourse({
  courseId,
  title,
  description,
  userId,
}: {
  courseId: string;
  title: string;
  description: string;
  userId: string;
}) {
  // Only members may ask for the settings of the course itself. If they differ,
  // the server refuses and says so.
  const canJoin = usePublicSettings().isOn("course.self-enrollment.enabled");
  const { error, clearError, isPending, joinAsStudent } = useJoinCourse(userId);

  return (
    <main>
      <PageHeader title={title} back={{ href: "/courses", label: "Courses" }} />
      {description && (
        <p className="mb-4 max-w-prose wrap-anywhere whitespace-pre-line text-fg-muted">
          {description}
        </p>
      )}
      {error && (
        <Alert severity="error" sx={{ mb: 2 }} onClose={clearError}>
          {error}
        </Alert>
      )}
      <EmptyState
        title="You are not a member of this course"
        icon={<SchoolOutlined />}
        action={
          canJoin ? (
            <Button
              variant="contained"
              loading={isPending}
              onClick={() => joinAsStudent(courseId)}
            >
              Join course
            </Button>
          ) : (
            <Button component={Link} href="/courses">
              Go to all courses
            </Button>
          )
        }
      >
        {canJoin
          ? "Join it to see its chapters."
          : "Only the administrators of the course can add you."}
      </EmptyState>
    </main>
  );
}
