import { create } from "zustand";
import { type DecorationItem, rarities } from "./types/Types";

export type ItemOrder = "name" | "rarity" | "unlockedTime";

/** Kept while the user moves between the categories. */
export const useItemListOptions = create<{
  order: ItemOrder;
  showLocked: boolean;
}>(() => ({ order: "rarity", showLocked: false }));

const comparators: Record<
  ItemOrder,
  (a: DecorationItem, b: DecorationItem) => number
> = {
  name: (a, b) => a.name.localeCompare(b.name),
  rarity: (a, b) => rarities.indexOf(a.rarity) - rarities.indexOf(b.rarity),
  unlockedTime: (a, b) => time(b) - time(a),
};

function time({ unlockedTime }: DecorationItem) {
  return unlockedTime ? Date.parse(unlockedTime) : 0;
}

export function sortItems(items: DecorationItem[], order: ItemOrder) {
  return items.toSorted(comparators[order]);
}
