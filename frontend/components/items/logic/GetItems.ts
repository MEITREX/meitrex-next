import type {
  CatalogueItem,
  DecorationItem,
  ItemStringType,
} from "../types/Types";
import catalogueData from "./catalogue.json";

const catalogue = catalogueData as Record<ItemStringType, CatalogueItem[]>;
const itemTypes = Object.keys(catalogue) as ItemStringType[];

type OwnedItem = {
  /** The id in the catalogue; the `id` of a `UserItem` names a user's copy. */
  readonly itemId: string;
  readonly unlocked: boolean;
  readonly equipped: boolean;
  readonly unlockedTime?: string | null;
};
type Inventory = { readonly items: readonly OwnedItem[] };

/** Colour and pattern themes are both backgrounds, and only one is equipped. */
function typesLike(type?: string): ItemStringType[] {
  if (!type) return itemTypes;
  if (type === "colorThemes" || type === "patternThemes") {
    return ["colorThemes", "patternThemes"];
  }
  return [type as ItemStringType];
}

function merge(owned: readonly OwnedItem[], type?: string): DecorationItem[] {
  const ownedById = new Map(owned.map((item) => [item.itemId, item]));
  return typesLike(type).flatMap((itemType) =>
    catalogue[itemType].flatMap((item) => {
      const mine = ownedById.get(item.id);
      return mine
        ? [
            {
              ...item,
              type: itemType,
              unlocked: mine.unlocked,
              equipped: mine.equipped,
              unlockedTime: mine.unlockedTime ?? null,
            },
          ]
        : [];
    }),
  );
}

export function findCatalogueItem(
  id: string | null | undefined,
): CatalogueItem | undefined {
  if (!id) return undefined;
  return itemTypes
    .flatMap((type) => catalogue[type])
    .find((item) => item.id === id);
}

export function getItemsMerged(
  inventory: Inventory | null | undefined,
  type?: string,
): DecorationItem[] {
  return merge(inventory?.items ?? [], type);
}

export function getUnlockedItemsAndNotEquiped(
  inventory: Inventory | null | undefined,
  type?: string,
): DecorationItem[] {
  return getItemsMerged(inventory, type).filter(
    (item) => item.unlocked && !item.equipped,
  );
}

export function getUnlockedItemAndEquiped(
  inventory: Inventory | null | undefined,
  type?: string,
): DecorationItem | undefined {
  return getItemsMerged(inventory, type).find(
    (item) => item.unlocked && item.equipped,
  );
}

/** What somebody shows next to their name. */
export type Decorations = {
  picture?: CatalogueItem;
  frame?: CatalogueItem;
  background?: CatalogueItem;
  tutor?: CatalogueItem;
};

export function equippedDecorations(items: DecorationItem[]): Decorations {
  const find = (type: ItemStringType) =>
    items.find(
      (item) =>
        item.equipped && item.unlocked && typesLike(type).includes(item.type),
    );
  return {
    picture: find("profilePics"),
    frame: find("profilePicFrames"),
    background: find("colorThemes"),
    tutor: find("tutors"),
  };
}
