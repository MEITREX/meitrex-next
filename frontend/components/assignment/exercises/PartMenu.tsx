import {
  ArrowDownward,
  ArrowUpward,
  DeleteOutlined,
  MoreVert,
} from "@mui/icons-material";
import {
  IconButton,
  ListItemIcon,
  ListItemText,
  Menu,
  MenuItem,
} from "@mui/material";
import { useState } from "react";

/** Moves or deletes one exercise or subexercise of a list. */
export function PartMenu({
  name,
  index,
  count,
  disabled = false,
  onMove,
  onDelete,
}: {
  /** For screen readers, for example "exercise 2". */
  name: string;
  index: number;
  count: number;
  /** The button stays enabled, because a disabled one would lose the focus. */
  disabled?: boolean;
  onMove: (from: number, to: number) => void;
  onDelete: () => void;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);

  function choose(action: () => void) {
    setAnchor(null);
    action();
  }

  return (
    <>
      <IconButton
        aria-label={`More for ${name}`}
        aria-haspopup="menu"
        aria-expanded={!!anchor}
        onClick={(event) => setAnchor(event.currentTarget)}
      >
        <MoreVert />
      </IconButton>
      <Menu anchorEl={anchor} open={!!anchor} onClose={() => setAnchor(null)}>
        <MenuItem
          disabled={disabled || index === 0}
          onClick={() => choose(() => onMove(index, index - 1))}
        >
          <ListItemIcon>
            <ArrowUpward />
          </ListItemIcon>
          <ListItemText>Move up</ListItemText>
        </MenuItem>
        <MenuItem
          disabled={disabled || index === count - 1}
          onClick={() => choose(() => onMove(index, index + 1))}
        >
          <ListItemIcon>
            <ArrowDownward />
          </ListItemIcon>
          <ListItemText>Move down</ListItemText>
        </MenuItem>
        <MenuItem disabled={disabled} onClick={() => choose(onDelete)}>
          <ListItemIcon>
            <DeleteOutlined />
          </ListItemIcon>
          <ListItemText>Delete</ListItemText>
        </MenuItem>
      </Menu>
    </>
  );
}
