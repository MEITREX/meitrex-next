import { MoreVert } from "@mui/icons-material";
import {
  IconButton,
  ListItemIcon,
  ListItemText,
  Menu,
  MenuItem,
} from "@mui/material";
import { type ReactNode, useState } from "react";

export type Action = {
  label: string;
  icon: ReactNode;
  onClick: () => void;
  disabled?: boolean;
  /** For actions that delete something. */
  danger?: boolean;
};

/** Button with three dots that opens a list of actions. */
export function ActionMenu({
  label,
  actions,
}: {
  /** What the actions belong to, for example "Actions for stage 1". */
  label: string;
  actions: Action[];
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  return (
    <>
      <IconButton
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={anchor !== null}
        onClick={(event) => setAnchor(event.currentTarget)}
      >
        <MoreVert />
      </IconButton>
      <Menu
        anchorEl={anchor}
        open={anchor !== null}
        onClose={() => setAnchor(null)}
      >
        {actions.map(({ label, icon, onClick, disabled, danger }) => (
          <MenuItem
            key={label}
            disabled={disabled}
            onClick={() => {
              setAnchor(null);
              onClick();
            }}
            sx={danger ? { color: "error.main" } : undefined}
          >
            <ListItemIcon sx={{ color: "inherit" }}>{icon}</ListItemIcon>
            <ListItemText>{label}</ListItemText>
          </MenuItem>
        ))}
      </Menu>
    </>
  );
}
