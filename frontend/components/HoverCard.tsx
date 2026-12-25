import { Popper } from "@mui/material";
import { type CSSProperties, type ReactNode, useState } from "react";

/**
 * Shows a small profile card while the mouse or the keyboard focus is on the
 * children. Taps go through to them.
 */
export function HoverCard({
  children,
  position = "bottom",
  cardStyle,
  background,
  foreground,
  nickname,
  patternThemeBool,
  frameBool,
  frame,
  profilePic,
}: {
  children?: ReactNode;
  position?: "bottom" | "top" | "left" | "right";
  cardStyle?: CSSProperties;
  /** Colour, or address of the picture if `patternThemeBool` is set. */
  background: string | null;
  foreground: string;
  nickname: string;
  patternThemeBool: boolean;
  frameBool: boolean;
  frame?: string | null;
  profilePic: string;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const picture = "absolute inset-0 size-full rounded-control object-cover";

  return (
    <>
      <div
        className="relative inline-block"
        tabIndex={0}
        onPointerEnter={(event) => {
          if (event.pointerType === "mouse") setAnchor(event.currentTarget);
        }}
        onPointerLeave={() => setAnchor(null)}
        onFocus={(event) => {
          if (event.currentTarget.matches(":focus-visible")) {
            setAnchor(event.currentTarget);
          }
        }}
        onBlur={() => setAnchor(null)}
      >
        {children}
      </div>
      <Popper
        open={anchor !== null}
        anchorEl={anchor}
        placement={position}
        modifiers={[{ name: "offset", options: { offset: [0, 10] } }]}
        sx={{ zIndex: "tooltip" }}
      >
        <div
          className="relative isolate min-h-30 min-w-55 overflow-hidden rounded-box bg-surface p-2 text-center shadow-popover"
          style={{
            ...(patternThemeBool || !background ? {} : { background }),
            ...cardStyle,
          }}
        >
          {patternThemeBool && background && (
            <img
              src={background}
              alt=""
              className="absolute inset-0 -z-10 size-full object-cover"
            />
          )}
          <div className="relative mx-auto mb-2.5 size-12">
            <img
              src={decodeURIComponent(profilePic)}
              alt=""
              className={picture}
            />
            {frameBool && frame && (
              <img src={decodeURIComponent(frame)} alt="" className={picture} />
            )}
          </div>
          <p
            className="text-lg font-bold wrap-anywhere"
            style={{ color: foreground }}
          >
            {nickname}
          </p>
        </div>
      </Popper>
    </>
  );
}
