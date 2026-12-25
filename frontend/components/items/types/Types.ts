export type ItemStringType =
  | "colorThemes"
  | "patternThemes"
  | "profilePicFrames"
  | "profilePics"
  | "tutors";

export type Rarity = "default" | "common" | "uncommon" | "rare" | "ultra_rare";

/** What the catalogue says about an item; the images are in public/decorations. */
export type CatalogueItem = {
  id: string;
  name: string;
  description: string;
  rarity: Rarity;
  moneyCost: number;
  sellCompensation: number;
  obtainableInShop: boolean;
  obtainableInLottery: boolean;
  obtainableAsReward: boolean;
  url?: string | null;
  /** Colours of a profile background. */
  foreColor?: string | null;
  backColor?: string | null;
};

/** An item of the catalogue together with what one user has done with it. */
export type DecorationItem = CatalogueItem & {
  type: ItemStringType;
  unlocked: boolean;
  equipped: boolean;
  unlockedTime: string | null;
};

type RarityStyle = { label: string; border: string; bg: string };

export const rarityMap: Record<Rarity, RarityStyle> = {
  default: {
    label: "Default",
    border: "var(--mx-line-control)",
    bg: "var(--mx-surface-muted)",
  },
  common: {
    label: "Common",
    border: "var(--mx-primary-light)",
    bg: "var(--mx-primary-soft)",
  },
  uncommon: {
    label: "Uncommon",
    border: "var(--mx-warning)",
    bg: "var(--mx-warning-soft)",
  },
  rare: {
    label: "Rare",
    border: "var(--mx-secondary)",
    bg: "var(--mx-secondary-soft)",
  },
  ultra_rare: {
    label: "Ultra rare",
    border: "var(--mx-error)",
    bg: "var(--mx-error-soft)",
  },
};

export const rarities = Object.keys(rarityMap) as Rarity[];
