import { MenuItem, TextField } from "@mui/material";
import { type ItemOrder, useItemListOptions } from "./itemOrder";

export function ItemOrderSelect({
  withNewest = false,
}: {
  /** Offer to sort by the day the user got the item. */
  withNewest?: boolean;
}) {
  const order = useItemListOptions((state) => state.order);

  return (
    <TextField
      select
      size="small"
      label="Sort by"
      value={order === "unlockedTime" && !withNewest ? "rarity" : order}
      onChange={(event) =>
        useItemListOptions.setState({ order: event.target.value as ItemOrder })
      }
      sx={{ minWidth: 140 }}
    >
      <MenuItem value="name">Name</MenuItem>
      <MenuItem value="rarity">Rarity</MenuItem>
      {withNewest && <MenuItem value="unlockedTime">Newest first</MenuItem>}
    </TextField>
  );
}
