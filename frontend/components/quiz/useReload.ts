import { useState } from "react";
import { fetchQuery, useRelayEnvironment } from "react-relay";
import type { GraphQLTaggedNode, Variables } from "relay-runtime";

/**
 * Loads queries again after a mutation; components that use them update by
 * themselves. Questions and flashcards have no `id`, so Relay cannot find them
 * in the answer of a mutation.
 */
export function useReload(
  queries: [query: GraphQLTaggedNode, variables: Variables][],
  onError: (error: unknown) => void,
): [reload: () => void, isReloading: boolean] {
  const environment = useRelayEnvironment();
  const [isReloading, setReloading] = useState(false);

  function reload() {
    setReloading(true);
    Promise.all(
      queries.map(([query, variables]) =>
        fetchQuery(environment, query, variables, {
          fetchPolicy: "network-only",
        }).toPromise(),
      ),
    )
      .catch(onError)
      .finally(() => setReloading(false));
  }

  return [reload, isReloading];
}
