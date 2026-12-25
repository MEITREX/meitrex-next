import type { ItemsApiPublicInventoriesQuery } from "@/__generated__/ItemsApiPublicInventoriesQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { Tab, Tabs } from "@mui/material";
import { useMemo, useState } from "react";
import { useLazyLoadQuery } from "react-relay";
import { publicInventoriesQuery } from "./api/ItemsApi";
import { ItemCard, ItemGrid } from "./ItemCard";
import { itemCategories } from "./itemCategories";
import { ItemDialog } from "./ItemDialog";
import { sortItems, useItemListOptions } from "./itemOrder";
import { ItemOrderSelect } from "./ItemOrderSelect";
import { getItemsMerged } from "./logic/GetItems";
import type { DecorationItem } from "./types/Types";

/** The items somebody else has collected, only to look at. */
export function PublicCollection({ userId }: { userId: string }) {
  const { inventoriesForUsers } =
    useLazyLoadQuery<ItemsApiPublicInventoriesQuery>(
      publicInventoriesQuery,
      { userIds: [userId] },
      { fetchPolicy: "store-and-network" },
    );
  const [category, setCategory] = useState(0);
  const order = useItemListOptions((state) => state.order);
  const [openItem, setOpenItem] = useState<DecorationItem>();

  const items = useMemo(
    () => getItemsMerged(inventoriesForUsers[0], itemCategories[category].type),
    [inventoriesForUsers, category],
  );
  const owned = sortItems(
    items.filter(({ unlocked }) => unlocked),
    // When others got something is not told.
    order === "unlockedTime" ? "rarity" : order,
  ).sort((a, b) => Number(b.equipped) - Number(a.equipped));

  // Nothing comes back for users who have opted out of gamification or share no
  // course with the current one.
  if (items.length === 0) return <EmptyState title="No items to show" />;

  return (
    <>
      <Tabs
        value={category}
        onChange={(_, index: number) => setCategory(index)}
        variant="scrollable"
        aria-label="Categories"
      >
        {itemCategories.map(({ path, label }) => (
          <Tab key={path} label={label} />
        ))}
      </Tabs>
      <div className="my-4 flex flex-wrap items-center gap-3">
        <p className="mr-auto text-fg-muted">
          {owned.length} of {items.length} collected
        </p>
        <ItemOrderSelect />
      </div>
      {owned.length === 0 ? (
        <EmptyState title="Nothing here yet" />
      ) : (
        <ItemGrid>
          {owned.map((item) => (
            <li key={item.id}>
              <ItemCard item={item} onOpen={() => setOpenItem(item)} />
            </li>
          ))}
        </ItemGrid>
      )}
      {openItem && (
        <ItemDialog item={openItem} onClose={() => setOpenItem(undefined)} />
      )}
    </>
  );
}
