import type { ItemsApiEquippedItemsQuery } from "@/__generated__/ItemsApiEquippedItemsQuery.graphql";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { DELETED_USER_ID } from "@/src/deletedUser";
import { useEffect, useState } from "react";
import { fetchQuery, useRelayEnvironment } from "react-relay";
import { equippedItemsQuery } from "./api/ItemsApi";
import { type Decorations, findCatalogueItem } from "./logic/GetItems";

/** The server takes no more users at once. */
const MAX_USERS = 100;

/**
 * Pictures, frames and backgrounds of the given users, by user id. Loads them
 * together and without suspending, so names can be shown right away.
 * Stays empty while items are switched off.
 */
export function useDecorations(
  userIds: readonly string[],
): ReadonlyMap<string, Decorations> {
  const environment = useRelayEnvironment();
  const { items } = useFeatures();
  const [known, setKnown] = useState<ReadonlyMap<string, Decorations>>(
    () => new Map(),
  );

  const missing = items
    ? [...new Set(userIds)]
        .filter((id) => id !== DELETED_USER_ID && !known.has(id))
        .join()
    : "";

  useEffect(() => {
    if (!missing) return;
    const ids = missing.split(",");
    const groups = Array.from(
      { length: Math.ceil(ids.length / MAX_USERS) },
      (_, index) => ids.slice(index * MAX_USERS, (index + 1) * MAX_USERS),
    );
    let isStopped = false;
    // Stored together, because every change of `known` starts this effect anew.
    Promise.all(
      groups.map((group) =>
        fetchQuery<ItemsApiEquippedItemsQuery>(
          environment,
          equippedItemsQuery,
          { userIds: group },
        ).toPromise(),
      ),
    ).then(
      (answers) => {
        if (isStopped) return;
        const found = answers.flatMap((data) => data?.equippedItems ?? []);
        setKnown(
          (old) =>
            new Map([
              ...old,
              ...found.map((equipped): [string, Decorations] => [
                equipped.userId,
                {
                  picture: findCatalogueItem(equipped.profilePictureId),
                  frame: findCatalogueItem(equipped.profilePictureFrameId),
                  background: findCatalogueItem(equipped.themeId),
                  tutor: findCatalogueItem(equipped.tutorId),
                },
              ]),
            ]),
        );
      },
      // Names and scores are complete without the pictures.
      (error: Error) => console.warn("Loading pictures failed", error),
    );
    return () => {
      isStopped = true;
    };
  }, [environment, missing]);

  return known;
}
