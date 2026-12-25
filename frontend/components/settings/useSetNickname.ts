import type { useSetNicknameMutation } from "@/__generated__/useSetNicknameMutation.graphql";
import { graphql, useMutation } from "react-relay";

/** Limit of the server. */
export const MAX_NICKNAME_LENGTH = 50;

export function useSetNickname() {
  return useMutation<useSetNicknameMutation>(graphql`
    mutation useSetNicknameMutation($nickname: String!) {
      setNickname(nickname: $nickname) {
        id
        nickname
      }
    }
  `);
}
