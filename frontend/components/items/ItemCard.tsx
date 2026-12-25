import { CheckCircle, LockOutlined } from "@mui/icons-material";
import { Coins } from "./Coins";
import { ItemImage } from "./ItemImage";
import { RarityChip } from "./RarityChip";
import { type DecorationItem, rarityMap } from "./types/Types";

/** One item in a list; a tap opens the details with everything one can do. */
export function ItemCard({
  item,
  price,
  onOpen,
}: {
  item: DecorationItem;
  /** Shown in the shop only. */
  price?: number;
  onOpen: () => void;
}) {
  const { border, bg } = rarityMap[item.rarity];
  const isLocked = price === undefined && !item.unlocked;

  return (
    <button
      type="button"
      aria-haspopup="dialog"
      onClick={onOpen}
      className="flex h-full w-full min-w-0 cursor-pointer flex-col gap-2 rounded-card border-2 p-2 text-left text-fg hover:shadow-popover"
      style={{ borderColor: border, backgroundColor: bg }}
    >
      <span className={`block w-full ${isLocked ? "opacity-40" : ""}`}>
        <ItemImage item={item} />
      </span>
      <span className="line-clamp-2 text-sm/5 font-medium wrap-anywhere">
        {item.name}
      </span>
      <span className="mt-auto flex flex-wrap items-center gap-x-2 gap-y-1 text-sm">
        <RarityChip rarity={item.rarity} />
        {price !== undefined && (
          <span className="font-medium">
            <Coins amount={price} />
          </span>
        )}
        {isLocked && (
          <span className="inline-flex items-center gap-1">
            <LockOutlined sx={{ fontSize: 16 }} />
            Locked
          </span>
        )}
        {item.equipped && (
          <span className="inline-flex items-center gap-1 font-medium text-success">
            <CheckCircle sx={{ fontSize: 16 }} />
            Equipped
          </span>
        )}
      </span>
    </button>
  );
}

export function ItemGrid({ children }: { children: React.ReactNode }) {
  return (
    <ul className="m-0 grid list-none grid-cols-[repeat(auto-fill,minmax(8.5rem,1fr))] gap-3 p-0 sm:grid-cols-[repeat(auto-fill,minmax(10rem,1fr))] sm:gap-4">
      {children}
    </ul>
  );
}
