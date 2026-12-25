import type { ItemsApiInventoryForUserQuery } from "@/__generated__/ItemsApiInventoryForUserQuery.graphql";
import { fetchQuery, graphql } from "react-relay";
import type {
  Environment,
  RecordProxy,
  RecordSourceSelectorProxy,
} from "relay-runtime";

export const inventoryForUserQuery = graphql`
  query ItemsApiInventoryForUserQuery {
    inventoryForUser {
      items {
        equipped
        id
        itemId
        uniqueDescription
        unlocked
        unlockedTime
      }
      unspentPoints
      userId
    }
  }
`;

/** Loads coins and items again, for example when the server knows better. */
export function refreshInventory(environment: Environment) {
  fetchQuery<ItemsApiInventoryForUserQuery>(
    environment,
    inventoryForUserQuery,
    {},
    { networkCacheConfig: { force: true } },
  ).subscribe({
    error: (error: Error) => console.warn("Loading coins failed", error),
  });
}

export const equipItemMutation = graphql`
  mutation ItemsApiEquipItemMutation($itemId: UUID!) {
    equipItem(itemId: $itemId) {
      items {
        equipped
        id
        itemId
        uniqueDescription
        unlocked
        unlockedTime
      }
      unspentPoints
      userId
    }
  }
`;

export const unequipItemMutation = graphql`
  mutation ItemsApiUnequipItemMutation($itemId: UUID!) {
    unequipItem(itemId: $itemId) {
      items {
        equipped
        id
        itemId
        uniqueDescription
        unlocked
        unlockedTime
      }
      unspentPoints
      userId
    }
  }
`;

export const buyItemMutation = graphql`
  mutation ItemsApiBuyItemMutation($itemId: UUID!) {
    buyItem(itemId: $itemId) {
      items {
        equipped
        id
        itemId
        uniqueDescription
        unlocked
        unlockedTime
      }
      unspentPoints
      userId
    }
  }
`;

/** What the given users show next to their name; at most 100 users. */
export const equippedItemsQuery = graphql`
  query ItemsApiEquippedItemsQuery($userIds: [UUID!]!) {
    equippedItems(userIds: $userIds) {
      userId
      profilePictureId
      profilePictureFrameId
      themeId
      tutorId
    }
  }
`;

/** Everything other users have collected. */
export const publicInventoriesQuery = graphql`
  query ItemsApiPublicInventoriesQuery($userIds: [UUID!]!) {
    inventoriesForUsers(userIds: $userIds) {
      items {
        equipped
        id
        itemId
        unlocked
      }
      userId
    }
  }
`;

/**
 * Updater for mutations that return the inventory: makes it the user's current
 * one, so that coins and pictures change everywhere on the page.
 */
export function storeInventory(field: "buyItem" | "equipItem" | "unequipItem") {
  return (store: RecordSourceSelectorProxy) => {
    const inventory: RecordProxy | null = store.getRootField(field as string);
    if (inventory)
      store.getRoot().setLinkedRecord(inventory, "inventoryForUser");
  };
}
