import type { useMemberNamesQuery } from "@/__generated__/useMemberNamesQuery.graphql";
import { chunk } from "lodash-es";
import { useEffect, useState } from "react";
import { fetchQuery, graphql, useRelayEnvironment } from "react-relay";

/** The server answers at most this many at once. */
const CHUNK = 1000;

export type MemberNames = { name: string; userName: string };

/**
 * Real names and account names by user id. For people who have not opened the
 * course yet, the server only gives what was typed to add them.
 */
export function useMemberNames(userIds: string[]) {
  const environment = useRelayEnvironment();
  const [names, setNames] = useState<ReadonlyMap<string, MemberNames>>(
    new Map(),
  );
  const key = userIds.join();

  useEffect(() => {
    if (!key) return;
    const requests = chunk(key.split(","), CHUNK).map((ids) =>
      fetchQuery<useMemberNamesQuery>(
        environment,
        graphql`
          query useMemberNamesQuery($ids: [UUID!]!) {
            findUserInfos(ids: $ids) {
              id
              userName
              firstName
              lastName
            }
          }
        `,
        { ids },
        { fetchPolicy: "store-or-network" },
      ).subscribe({
        next: ({ findUserInfos }) =>
          setNames(
            (known) =>
              new Map([
                ...known,
                ...findUserInfos.flatMap((user): [string, MemberNames][] => {
                  if (!user) return [];
                  const { id, userName, firstName, lastName } = user;
                  const name = `${firstName} ${lastName}`.trim() || userName;
                  return [[id, { name, userName }]];
                }),
              ]),
          ),
        error: console.error,
      }),
    );
    return () => requests.forEach((request) => request.unsubscribe());
  }, [environment, key]);

  return names;
}
