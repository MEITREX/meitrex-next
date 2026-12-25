import type { LotteryApiLotteryEquipItemMutation } from "@/__generated__/LotteryApiLotteryEquipItemMutation.graphql";
import { type DecorationItem, rarityMap } from "@/components/items/types/Types";
import { lotteryApiLotteryEquipItemMutation } from "@/components/lottery/api/LotteryApi";
import { Button } from "@mui/material";
import dayjs from "dayjs";
import { useState } from "react";
import { useMutation } from "react-relay";

/** One item with a button to wear it. */
export default function Item({ item }: { item: DecorationItem }) {
  const [state, setState] = useState<"equipped" | "failed">();
  const [equipItem, isEquipping] =
    useMutation<LotteryApiLotteryEquipItemMutation>(
      lotteryApiLotteryEquipItemMutation,
    );

  return (
    <div className="flex h-full flex-col items-center justify-center gap-2 px-11 text-center">
      <div
        className="relative size-30 flex-none overflow-hidden rounded-box border-3"
        style={{
          borderColor: rarityMap[item.rarity].border,
          backgroundColor: item.backColor ?? undefined,
        }}
      >
        {item.url ? (
          <img src={item.url} alt="" className="size-full object-cover" />
        ) : (
          <span
            className="absolute inset-1/5"
            style={{ backgroundColor: item.foreColor ?? undefined }}
          />
        )}
      </div>
      <div className="font-medium wrap-anywhere">{item.name}</div>
      <div className="text-[13px] text-fg-muted">
        {item.rarity.replace("_", " ")}
        {item.unlockedTime &&
          ` · yours since ${dayjs(item.unlockedTime).format("D MMM YYYY")}`}
      </div>
      {item.description && (
        <p className="line-clamp-2 text-sm">{item.description}</p>
      )}
      <Button
        size="small"
        variant="outlined"
        loading={isEquipping}
        disabled={state === "equipped"}
        onClick={() =>
          equipItem({
            variables: { itemId: item.id },
            onCompleted: () => setState("equipped"),
            onError: () => setState("failed"),
          })
        }
      >
        {state === "equipped" ? "Equipped" : "Equip"}
      </Button>
      {state === "failed" && (
        <p role="alert" className="text-sm text-error">
          This did not work. Try again later.
        </p>
      )}
    </div>
  );
}
