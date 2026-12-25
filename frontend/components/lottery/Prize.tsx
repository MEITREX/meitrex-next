import { Coins } from "@/components/items/Coins";
import { ItemImage } from "@/components/items/ItemImage";
import { RarityChip } from "@/components/items/RarityChip";
import type { CatalogueItem, Rarity } from "@/components/items/types/Types";
import { useItemActions } from "@/components/items/useItemActions";
import { Button } from "@mui/material";
import { useState } from "react";
import Confetti from "react-confetti";
import { createPortal } from "react-dom";

const confettiColors: Partial<Record<Rarity, string[]>> = {
  rare: ["--mx-secondary", "--mx-secondary-light", "--mx-secondary-soft"],
  ultra_rare: ["--mx-error", "--mx-error-light", "--mx-warning-soft"],
};

export function Prize({
  item,
  soldFor,
}: {
  item: CatalogueItem;
  /** Coins for an item that the user already had. */
  soldFor?: number;
}) {
  const { equip, isBusy } = useItemActions();
  const [isEquipped, setEquipped] = useState(false);

  return (
    <div role="status" className="flex w-full flex-col items-center gap-2">
      <div className="w-36">
        <ItemImage item={item} />
      </div>
      <h3 className="text-base font-medium wrap-anywhere">{item.name}</h3>
      <RarityChip rarity={item.rarity} />
      {item.description && (
        <p className="text-sm text-fg-muted">{item.description}</p>
      )}
      {soldFor !== undefined ? (
        <p>
          You already have this one, so it was sold for{" "}
          <Coins amount={soldFor} />
        </p>
      ) : (
        <Button
          variant="outlined"
          loading={isBusy}
          disabled={isEquipped}
          onClick={() => equip(item, () => setEquipped(true))}
        >
          {isEquipped ? "Equipped" : "Equip"}
        </Button>
      )}
      <Celebration rarity={item.rarity} />
    </div>
  );
}

function Celebration({ rarity }: { rarity: Rarity }) {
  const variables = confettiColors[rarity];
  if (!variables || matchMedia("(prefers-reduced-motion: reduce)").matches) {
    return null;
  }

  // The canvas cannot read CSS variables by itself.
  const style = getComputedStyle(document.documentElement);
  const colors = variables.map((name) => style.getPropertyValue(name).trim());
  return createPortal(
    <Confetti
      colors={colors}
      width={window.innerWidth}
      height={window.innerHeight}
      numberOfPieces={250}
      recycle={false}
      style={{ position: "fixed", zIndex: 1400, pointerEvents: "none" }}
    />,
    document.body,
  );
}
