import { useShellDataQuery } from "@/__generated__/useShellDataQuery.graphql";
import { PageView, usePageView } from "@/src/currentView";
import dayjs from "dayjs";
import { graphql, useLazyLoadQuery } from "react-relay";

/** The signed-in user's courses and rights, as the navigation needs them. */
export function useShellData() {
  const [pageView] = usePageView();
  const isLecturerView = pageView === PageView.Lecturer;

  const { currentUserInfo } = useLazyLoadQuery<useShellDataQuery>(
    graphql`
      query useShellDataQuery {
        currentUserInfo {
          id
          realmRoles
          courseMemberships {
            role
            courseId
            course {
              id
              title
              startDate
              endDate
              published
            }
          }
        }
      }
    `,
    {},
  );

  const { realmRoles, courseMemberships } = currentUserInfo;
  const isStaff = (role: string) =>
    role === "TUTOR" || role === "ADMINISTRATOR";

  const courses = courseMemberships
    .filter(({ role, course }) =>
      isLecturerView
        ? isStaff(role)
        : course.published &&
          !dayjs().isBefore(course.startDate) &&
          !dayjs().isAfter(course.endDate),
    )
    .map(({ course }) => course);

  return {
    userId: currentUserInfo.id,
    isLecturerView,
    canSwitchView:
      realmRoles.includes("SUPER_USER") ||
      realmRoles.includes("COURSE_CREATOR") ||
      courseMemberships.some(({ role }) => isStaff(role)),
    courses,
    coursesTitle: isLecturerView ? "Courses I teach" : "Courses this semester",
  };
}
