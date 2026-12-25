import type { usePlayerTypesQuery } from "@/__generated__/usePlayerTypesQuery.graphql";
import type { usePlayerTypesUserQuery } from "@/__generated__/usePlayerTypesUserQuery.graphql";
import { graphql, useLazyLoadQuery } from "react-relay";

/** What the survey has said about the signed-in user. */
export function usePlayerTypes() {
  const { currentUserInfo } = useLazyLoadQuery<usePlayerTypesUserQuery>(
    graphql`
      query usePlayerTypesUserQuery {
        currentUserInfo {
          id
          nickname
        }
      }
    `,
    {},
  );
  const { getPlayerHexadScoreById } = useLazyLoadQuery<usePlayerTypesQuery>(
    graphql`
      query usePlayerTypesQuery($userId: UUID!) {
        getPlayerHexadScoreById(userId: $userId) {
          defaultInput
          scores {
            type
            value
          }
        }
      }
    `,
    { userId: currentUserInfo.id },
    { fetchPolicy: "store-and-network" },
  );
  return {
    userId: currentUserInfo.id,
    nickname: currentUserInfo.nickname,
    /** False also for users who have skipped the survey. */
    isAnswered: !getPlayerHexadScoreById.defaultInput,
    scores: getPlayerHexadScoreById.scores,
  };
}
