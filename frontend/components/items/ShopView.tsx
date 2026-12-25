import type { ItemsApiInventoryForUserQuery } from "@/__generated__/ItemsApiInventoryForUserQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { Button } from "@mui/material";
import { useMemo, useState } from "react";
import { useLazyLoadQuery } from "react-relay";
import { inventoryForUserQuery } from "./api/ItemsApi";
import { Coins } from "./Coins";
import { ItemCard, ItemGrid } from "./ItemCard";
import { ItemDialog } from "./ItemDialog";
import { sortItems, useItemListOptions } from "./itemOrder";
import { ItemOrderSelect } from "./ItemOrderSelect";
import { getItemsMerged } from "./logic/GetItems";
import type { DecorationItem, ItemStringType } from "./types/Types";
import { useItemActions } from "./useItemActions";

/** Items of one category that the user can still buy. */
export function ShopView({ type }: { type: ItemStringType }) {
  const { inventoryForUser } = useLazyLoadQuery<ItemsApiInventoryForUserQuery>(
    inventoryForUserQuery,
    {},
    { fetchPolicy: "store-and-network" },
  );
  const order = useItemListOptions((state) => state.order);
  const [openItem, setOpenItem] = useState<DecorationItem>();

  const items = useMemo(
    () =>
      sortItems(
        getItemsMerged(inventoryForUser, type).filter(
          (item) => item.obtainableInShop && !item.unlocked,
        ),
        order === "unlockedTime" ? "rarity" : order,
      ),
    [inventoryForUser, type, order],
  );

  return (
    <>
      <div className="my-4 flex flex-wrap items-center justify-end gap-3">
        <ItemOrderSelect />
      </div>
      {items.length === 0 ? (
        <EmptyState title="You have everything">
          There is nothing left to buy in this category.
        </EmptyState>
      ) : (
        <ItemGrid>
          {items.map((item) => (
            <li key={item.id}>
              <ItemCard
                item={item}
                price={item.moneyCost}
                onOpen={() => setOpenItem(item)}
              />
            </li>
          ))}
        </ItemGrid>
      )}
      {openItem && (
        <ShopDialog
          item={openItem}
          coins={inventoryForUser.unspentPoints}
          onClose={() => setOpenItem(undefined)}
        />
      )}
    </>
  );
}

function ShopDialog({
  item,
  coins,
  onClose,
}: {
  item: DecorationItem;
  coins: number;
  onClose: () => void;
}) {
  const { buy, isBusy } = useItemActions();
  const missing = item.moneyCost - coins;

  return (
    <ItemDialog
      item={item}
      notice={
        missing > 0 ? (
          <>
            Not enough coins: this costs <Coins amount={item.moneyCost} /> and
            you have <Coins amount={coins} />.
          </>
        ) : undefined
      }
      action={
        <Button
          variant="contained"
          disabled={missing > 0}
          loading={isBusy}
          onClick={() => buy(item, onClose)}
        >
          Buy for&nbsp;
          <Coins amount={item.moneyCost} />
        </Button>
      }
      onClose={onClose}
    />
  );
}
