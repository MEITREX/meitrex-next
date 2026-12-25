import type { useStudentNamesQuery } from "@/__generated__/useStudentNamesQuery.graphql";
import { personName } from "@/components/assignment/shared/format";
import { useMemo } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

/** The server answers for at most this many users at once. */
const MAX_USERS = 1000;

export type UserName = { name: string; searchText: string };

/** Names by user id. Users who were deleted are missing. */
export function useStudentNames(ids: readonly string[]) {
  const { findUserInfos } = useLazyLoadQuery<useStudentNamesQuery>(
    graphql`
      query useStudentNamesQuery($ids: [UUID!]!) {
        findUserInfos(ids: $ids) {
          id
          firstName
          lastName
          userName
          nickname
        }
      }
    `,
    { ids: [...new Set(ids)].slice(0, MAX_USERS) },
  );

  return useMemo(
    () =>
      new Map(
        findUserInfos.flatMap((user): [string, UserName][] =>
          user
            ? [
                [
                  user.id,
                  {
                    name: personName(user),
                    searchText: [
                      user.firstName,
                      user.lastName,
                      user.userName,
                      user.nickname,
                    ].join(" "),
                  },
                ],
              ]
            : [],
        ),
      ),
    [findUserInfos],
  );
}
