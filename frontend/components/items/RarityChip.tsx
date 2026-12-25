import { type Rarity, rarityMap } from "./types/Types";

export function RarityChip({ rarity }: { rarity: Rarity }) {
  const { label, border, bg } = rarityMap[rarity];
  return (
    <span
      className="inline-flex rounded-full border px-2 py-0.5 text-xs font-medium whitespace-nowrap text-fg"
      style={{ borderColor: border, backgroundColor: bg }}
    >
      {label}
    </span>
  );
}
