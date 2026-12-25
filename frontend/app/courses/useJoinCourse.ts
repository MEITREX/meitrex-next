import type { useJoinCourseMutation } from "@/__generated__/useJoinCourseMutation.graphql";
import type { useJoinCoursePromoteMutation } from "@/__generated__/useJoinCoursePromoteMutation.graphql";
import { errorText, hasErrorCode } from "@/src/request";
import { PageView, usePageView } from "@/src/currentView";
import { useRouter } from "@/src/navigation";
import { useState } from "react";
import { graphql, useMutation } from "react-relay";
import type { RecordProxy, RecordSourceProxy } from "relay-runtime";

/** Joins a course and opens it. */
export function useJoinCourse(userId: string) {
  const router = useRouter();
  const [, setPageView] = usePageView();
  const [error, setError] = useState<string>();

  const [join, isJoining] = useMutation<useJoinCourseMutation>(graphql`
    mutation useJoinCourseMutation($courseId: UUID!) {
      joinCourse(courseId: $courseId) {
        courseId
        role
        course {
          id
          title
          startDate
          endDate
          published
        }
      }
    }
  `);
  const [promote, isPromoting] = useMutation<useJoinCoursePromoteMutation>(
    graphql`
      mutation useJoinCoursePromoteMutation($input: CourseMembershipInput!) {
        updateMembership(input: $input) {
          courseId
          role
          course {
            id
            title
            startDate
            endDate
            published
          }
        }
      }
    `,
  );

  const onError = (problem: Error) =>
    setError(
      hasErrorCode(problem, "FEATURE_DISABLED")
        ? "You cannot join this course yourself. Ask its lecturers to add you."
        : errorText(problem),
    );

  /** Opens the course as somebody who learns in it. */
  const openAsStudent = (courseId: string) => {
    setPageView(PageView.Student);
    router.push(`/courses/${courseId}`);
  };

  const joinAndThen = (courseId: string, onJoined: () => void) => {
    setError(undefined);
    join({
      variables: { courseId },
      updater: (store) =>
        storeMembership(store, courseId, store.getRootField("joinCourse")),
      onError,
      onCompleted: onJoined,
    });
  };

  const makeAdministrator = (courseId: string) => {
    setError(undefined);
    promote({
      variables: { input: { courseId, userId, role: "ADMINISTRATOR" } },
      updater: (store) =>
        storeMembership(
          store,
          courseId,
          store.getRootField("updateMembership"),
        ),
      onError,
      onCompleted: () => router.push(`/courses/${courseId}`),
    });
  };

  return {
    error,
    clearError: () => setError(undefined),
    isPending: isJoining || isPromoting,
    openAsStudent,
    joinAsStudent: (courseId: string) =>
      joinAndThen(courseId, () => openAsStudent(courseId)),
    /** Only super users have the right to do this. */
    joinAsAdministrator: (courseId: string) =>
      joinAndThen(courseId, () => makeAdministrator(courseId)),
    makeAdministrator,
  };
}

/** Shows the course in the navigation right away. */
function storeMembership(
  store: RecordSourceProxy,
  courseId: string,
  membership: RecordProxy | null | undefined,
) {
  const user = store.getRoot().getLinkedRecord("currentUserInfo");
  if (!user || !membership) return;
  const others = (user.getLinkedRecords("courseMemberships") ?? []).filter(
    (other) => other?.getValue("courseId") !== courseId,
  );
  user.setLinkedRecords([...others, membership], "courseMemberships");
}
