import type { useUserNamesQuery } from "@/__generated__/useUserNamesQuery.graphql";
import { graphql, useLazyLoadQuery } from "react-relay";

/** The server names no more people at once. */
const MAX_IDS = 1_000;

/**
 * Names of members of the course by id, for staff. The most important ids come
 * first. People who left the course are missing: the server hides them.
 */
export function useUserNames(ids: string[]) {
  const { findUserInfos } = useLazyLoadQuery<useUserNamesQuery>(
    graphql`
      query useUserNamesQuery($ids: [UUID!]!) {
        findUserInfos(ids: $ids) {
          id
          userName
          firstName
          lastName
        }
      }
    `,
    // Sorted, so that a student who starts does not cause a new request.
    { ids: ids.slice(0, MAX_IDS).sort() },
  );
  return new Map(
    findUserInfos.flatMap((user) =>
      user
        ? [
            [
              user.id,
              [user.firstName, user.lastName].filter(Boolean).join(" ") ||
                user.userName,
            ],
          ]
        : [],
    ),
  );
}
