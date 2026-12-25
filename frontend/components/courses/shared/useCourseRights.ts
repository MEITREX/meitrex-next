import type { useCourseRightsQuery } from "@/__generated__/useCourseRightsQuery.graphql";
import { graphql, useLazyLoadQuery } from "react-relay";

/** What the user may do in a course. The server checks this as well. */
export function useCourseRights(courseId: string) {
  const { currentUserInfo } = useLazyLoadQuery<useCourseRightsQuery>(
    graphql`
      query useCourseRightsQuery {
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
  const role = currentUserInfo.courseMemberships.find(
    (membership) => membership.courseId === courseId,
  )?.role;
  const isSuperUser = currentUserInfo.realmRoles.includes("SUPER_USER");
  const canEdit = isSuperUser || role === "ADMINISTRATOR";
  return {
    isMember: role !== undefined,
    /** Others may only see its name and join it. */
    canOpen: isSuperUser || role !== undefined,
    canEdit,
    canSeeMembers: canEdit || role === "TUTOR",
  };
}
