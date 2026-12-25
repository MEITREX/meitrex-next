import { AppDialog } from "@/components/ui/AppDialog";
import { Alert, Button } from "@mui/material";
import type { ReactNode } from "react";
import { ItemImage } from "./ItemImage";
import { RarityChip } from "./RarityChip";
import type { DecorationItem } from "./types/Types";

/** Large picture and description of an item. */
export function ItemDialog({
  item,
  notice,
  action,
  onClose,
}: {
  item: DecorationItem;
  /** Why something is not possible, or how to get the item. */
  notice?: ReactNode;
  action?: ReactNode;
  onClose: () => void;
}) {
  return (
    <AppDialog
      open
      compact
      size="xs"
      title={item.name}
      onClose={onClose}
      actions={
        <>
          <Button onClick={onClose}>Close</Button>
          {action}
        </>
      }
    >
      <div className="flex flex-col items-center gap-3 text-center">
        <div className="w-full max-w-60">
          <ItemImage item={item} />
        </div>
        <RarityChip rarity={item.rarity} />
        {item.description && (
          <p className="wrap-anywhere">{item.description}</p>
        )}
        {notice && (
          <Alert severity="info" sx={{ width: "100%", textAlign: "left" }}>
            {notice}
          </Alert>
        )}
      </div>
    </AppDialog>
  );
}
