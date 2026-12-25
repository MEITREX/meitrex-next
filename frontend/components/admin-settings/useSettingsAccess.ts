import { useSettingsAccessQuery } from "@/__generated__/useSettingsAccessQuery.graphql";
import { graphql, useLazyLoadQuery } from "react-relay";

/** Who may change settings. The server checks this as well. */
export function useSettingsAccess() {
  const { currentUserInfo } = useLazyLoadQuery<useSettingsAccessQuery>(
    graphql`
      query useSettingsAccessQuery {
        currentUserInfo {
          id
          realmRoles
          courseMemberships {
            role
            courseId
            course {
              id
            }
          }
        }
      }
    `,
    {},
  );
  const isSuperUser = currentUserInfo.realmRoles.includes("SUPER_USER");

  return {
    isSuperUser,
    canCreateCourses:
      isSuperUser || currentUserInfo.realmRoles.includes("COURSE_CREATOR"),
    canAdministrate: (courseId: string) =>
      isSuperUser ||
      currentUserInfo.courseMemberships.some(
        (membership) =>
          membership.courseId === courseId &&
          membership.role === "ADMINISTRATOR",
      ),
  };
}
