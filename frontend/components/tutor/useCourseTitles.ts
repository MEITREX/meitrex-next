import type { useCourseTitlesQuery } from "@/__generated__/useCourseTitlesQuery.graphql";
import { useMemo } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

/** The titles of the user's courses by course id. */
export function useCourseTitles(): Map<string, string> {
  const { currentUserInfo } = useLazyLoadQuery<useCourseTitlesQuery>(
    graphql`
      query useCourseTitlesQuery {
        currentUserInfo {
          id
          courseMemberships {
            courseId
            course {
              id
              title
            }
          }
        }
      }
    `,
    {},
  );
  return useMemo(
    () =>
      new Map(
        currentUserInfo.courseMemberships.map(({ course }) => [
          course.id,
          course.title,
        ]),
      ),
    [currentUserInfo],
  );
}
