import type { useRequestBuildMutation } from "@/__generated__/useRequestBuildMutation.graphql";
import { useState } from "react";
import { graphql, useMutation } from "react-relay";
import { errorText } from "@/src/request";

/**
 * Queues a build of the newest commit, unless it has a build that worked. It
 * repeats a build that ended in a system error, and picks up a push that the
 * server accepted but did not queue.
 */
export function useRequestBuild(
  repositoryId: string,
  onChange: () => Promise<void>,
) {
  const [error, setError] = useState<string | null>(null);
  const [request, isRequesting] = useMutation<useRequestBuildMutation>(graphql`
    mutation useRequestBuildMutation($repositoryId: UUID!) {
      requestProgrammingBuild(repositoryId: $repositoryId) {
        id
        build {
          submissionId
          state
          phase
          queuePosition
        }
      }
    }
  `);
  return {
    isRequesting,
    error,
    requestBuild: () => {
      setError(null);
      request({
        variables: { repositoryId },
        onCompleted: () => void onChange(),
        onError: (failure) => setError(errorText(failure)),
      });
    },
  };
}
