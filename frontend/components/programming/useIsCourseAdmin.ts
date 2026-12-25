import type { useIsCourseAdminQuery } from "@/__generated__/useIsCourseAdminQuery.graphql";
import { graphql, useLazyLoadQuery } from "react-relay";

/** Whether the user administrates the course. The server checks it again. */
export function useIsCourseAdmin(courseId: string) {
  const { currentUserInfo: user } = useLazyLoadQuery<useIsCourseAdminQuery>(
    graphql`
      query useIsCourseAdminQuery {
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
    {},
  );
  return (
    user.realmRoles.includes("SUPER_USER") ||
    user.courseMemberships.some(
      (membership) =>
        membership.courseId === courseId && membership.role === "ADMINISTRATOR",
    )
  );
}
