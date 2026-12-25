import type { ItemsApiInventoryForUserQuery } from "@/__generated__/ItemsApiInventoryForUserQuery.graphql";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { EmptyState } from "@/components/ui/EmptyState";
import { Button, FormControlLabel, Switch } from "@mui/material";
import { Link } from "@/src/navigation";
import { useMemo, useState } from "react";
import { useLazyLoadQuery } from "react-relay";
import { inventoryForUserQuery } from "./api/ItemsApi";
import { ItemCard, ItemGrid } from "./ItemCard";
import { ItemDialog } from "./ItemDialog";
import { itemCategories } from "./itemCategories";
import { sortItems, useItemListOptions } from "./itemOrder";
import { ItemOrderSelect } from "./ItemOrderSelect";
import { getItemsMerged } from "./logic/GetItems";
import type { DecorationItem, ItemStringType } from "./types/Types";
import { useItemActions } from "./useItemActions";

/** The user's own items of one category, to equip and unequip. */
export function InventoryView({ type }: { type: ItemStringType }) {
  const { inventoryForUser } = useLazyLoadQuery<ItemsApiInventoryForUserQuery>(
    inventoryForUserQuery,
    {},
    { fetchPolicy: "store-and-network" },
  );
  const { order, showLocked } = useItemListOptions();
  const [openId, setOpenId] = useState<string>();

  const items = useMemo(
    () => getItemsMerged(inventoryForUser, type),
    [inventoryForUser, type],
  );
  const shown = sortItems(
    items.filter(({ unlocked }) => unlocked || showLocked),
    order,
  ).sort((a, b) => Number(b.equipped) - Number(a.equipped));
  const openItem = items.find(({ id }) => id === openId);

  return (
    <>
      <div className="my-4 flex flex-wrap items-center gap-x-5 gap-y-3">
        <p className="mr-auto text-fg-muted">
          {items.filter(({ unlocked }) => unlocked).length} of {items.length}{" "}
          collected
        </p>
        <FormControlLabel
          control={
            <Switch
              checked={showLocked}
              onChange={(event) =>
                useItemListOptions.setState({
                  showLocked: event.target.checked,
                })
              }
            />
          }
          label="Show locked items"
          sx={{ mr: 0 }}
        />
        <ItemOrderSelect withNewest />
      </div>
      {shown.length === 0 ? (
        <EmptyState
          title="Nothing here yet"
          action={
            <Button component={Link} href={shopHref(type)} variant="outlined">
              Go to the shop
            </Button>
          }
        >
          Items you buy or win appear here.
        </EmptyState>
      ) : (
        <ItemGrid>
          {shown.map((item) => (
            <li key={item.id}>
              <ItemCard item={item} onOpen={() => setOpenId(item.id)} />
            </li>
          ))}
        </ItemGrid>
      )}
      {openItem && (
        <InventoryDialog item={openItem} onClose={() => setOpenId(undefined)} />
      )}
    </>
  );
}

function InventoryDialog({
  item,
  onClose,
}: {
  item: DecorationItem;
  onClose: () => void;
}) {
  const { equip, unequip, isBusy } = useItemActions();
  const { lottery } = useFeatures();

  // There is always a picture and a tutor, so one can only be replaced.
  const isReplaceOnly = item.type === "tutors" || item.type === "profilePics";

  if (!item.unlocked) {
    return (
      <ItemDialog
        item={item}
        notice={`You do not have this item yet. ${howToGet(item, lottery)}`}
        action={
          item.obtainableInShop ? (
            <Button
              component={Link}
              href={shopHref(item.type)}
              variant="contained"
            >
              Go to the shop
            </Button>
          ) : undefined
        }
        onClose={onClose}
      />
    );
  }
  if (item.equipped && isReplaceOnly) {
    return (
      <ItemDialog
        item={item}
        notice="This one is equipped. Equip another one to replace it."
        onClose={onClose}
      />
    );
  }
  return (
    <ItemDialog
      item={item}
      action={
        <Button
          variant="contained"
          loading={isBusy}
          onClick={() => (item.equipped ? unequip : equip)(item, onClose)}
        >
          {item.equipped ? "Unequip" : "Equip"}
        </Button>
      }
      onClose={onClose}
    />
  );
}

function howToGet(item: DecorationItem, hasLottery: boolean) {
  const isWinnable = item.obtainableInLottery && hasLottery;
  if (item.obtainableInShop) {
    return isWinnable
      ? "Buy it in the shop or win it in the lottery."
      : "Buy it in the shop.";
  }
  if (isWinnable) return "You can win it in the lottery.";
  return "You can get it as a reward for submissions.";
}

/** The shop at the category of the given type. */
function shopHref(type: ItemStringType) {
  // Pattern themes are backgrounds too, but the category goes by colour themes.
  const categoryType = type === "patternThemes" ? "colorThemes" : type;
  const category = itemCategories.find((each) => each.type === categoryType);
  return `/items/shop/${category?.path ?? itemCategories[0].path}`;
}
