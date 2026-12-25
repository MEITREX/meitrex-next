import type { ItemsApiBuyItemMutation } from "@/__generated__/ItemsApiBuyItemMutation.graphql";
import type { ItemsApiEquipItemMutation } from "@/__generated__/ItemsApiEquipItemMutation.graphql";
import type { ItemsApiUnequipItemMutation } from "@/__generated__/ItemsApiUnequipItemMutation.graphql";
import { errorText, firstError } from "@/src/request";
import toast from "react-hot-toast";
import { useMutation, useRelayEnvironment } from "react-relay";
import {
  buyItemMutation,
  equipItemMutation,
  refreshInventory,
  storeInventory,
  unequipItemMutation,
} from "./api/ItemsApi";
import type { CatalogueItem } from "./types/Types";

/** Buying, equipping and unequipping, with a short message about the result. */
export function useItemActions() {
  const environment = useRelayEnvironment();
  const [commitBuy, isBuying] =
    useMutation<ItemsApiBuyItemMutation>(buyItemMutation);
  const [commitEquip, isEquipping] =
    useMutation<ItemsApiEquipItemMutation>(equipItemMutation);
  const [commitUnequip, isUnequipping] =
    useMutation<ItemsApiUnequipItemMutation>(unequipItemMutation);

  const onError = (error: Error) => void toast.error(errorText(error));

  function buy(item: CatalogueItem, onDone: () => void) {
    commitBuy({
      variables: { itemId: item.id },
      updater: storeInventory("buyItem"),
      onError,
      onCompleted({ buyItem }, errors) {
        if (!buyItem) {
          // Perhaps coins were spent or the item was bought in another window.
          refreshInventory(environment);
          toast.error(firstError(errors) ?? "This did not work.");
          return;
        }
        toast.success(`${item.name} is yours`);
        onDone();
      },
    });
  }

  function equip(item: CatalogueItem, onDone: () => void) {
    commitEquip({
      variables: { itemId: item.id },
      updater: storeInventory("equipItem"),
      onError,
      onCompleted({ equipItem }, errors) {
        if (!equipItem) {
          toast.error(firstError(errors) ?? "This did not work.");
          return;
        }
        toast.success(`${item.name} is equipped`);
        onDone();
      },
    });
  }

  function unequip(item: CatalogueItem, onDone: () => void) {
    commitUnequip({
      variables: { itemId: item.id },
      updater: storeInventory("unequipItem"),
      onError,
      onCompleted({ unequipItem }, errors) {
        if (!unequipItem) {
          toast.error(firstError(errors) ?? "This did not work.");
          return;
        }
        toast.success(`${item.name} is no longer equipped`);
        onDone();
      },
    });
  }

  return {
    buy,
    equip,
    unequip,
    isBusy: isBuying || isEquipping || isUnequipping,
  };
}
