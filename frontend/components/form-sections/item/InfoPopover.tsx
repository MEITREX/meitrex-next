import { InfoOutlined } from "@mui/icons-material";
import { IconButton, Popover } from "@mui/material";
import { type ReactNode, useState } from "react";

/** Button that explains the field beside it. */
export default function InfoPopover({
  children,
  label = "Explain",
}: {
  children: ReactNode;
  label?: string;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  return (
    <>
      <IconButton
        aria-label={label}
        onClick={(event) => setAnchor(event.currentTarget)}
      >
        <InfoOutlined />
      </IconButton>
      <Popover
        open={anchor !== null}
        onClose={() => setAnchor(null)}
        anchorEl={anchor}
        anchorOrigin={{ vertical: "bottom", horizontal: "right" }}
        transformOrigin={{ vertical: "top", horizontal: "center" }}
      >
        <div className="max-w-md p-4">{children}</div>
      </Popover>
    </>
  );
}
