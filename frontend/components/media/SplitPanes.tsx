import { clamp } from "lodash-es";
import { type ReactNode, useRef, useState } from "react";

const MIN_SHARE = 25;
const MAX_SHARE = 75;

/**
 * Two panes side by side with a line between them that can be moved, or only
 * one of them. The hidden pane stays mounted, so a video goes on playing.
 */
export function SplitPanes({
  left,
  right,
  shown = "both",
  label,
}: {
  left: ReactNode;
  /** Nothing if there is only one pane. */
  right?: ReactNode;
  shown?: "both" | "left" | "right";
  /** Name of the left pane, whose width the line changes. */
  label: string;
}) {
  const [share, setShare] = useState(50);
  const grid = useRef<HTMLDivElement>(null);
  const isSplit = !!right && shown === "both";
  const change = (next: number) =>
    setShare(clamp(Math.round(next), MIN_SHARE, MAX_SHARE));

  return (
    <div
      ref={grid}
      className="grid"
      style={{
        gridTemplateColumns: isSplit
          ? `minmax(0, ${share}fr) 28px minmax(0, ${100 - share}fr)`
          : "minmax(0, 1fr)",
      }}
    >
      <div className="min-w-0" hidden={!!right && shown === "right"}>
        {left}
      </div>
      {isSplit && (
        <div
          role="separator"
          aria-orientation="vertical"
          aria-label={`Width of ${label}`}
          aria-valuenow={share}
          aria-valuemin={MIN_SHARE}
          aria-valuemax={MAX_SHARE}
          tabIndex={0}
          onPointerDown={(event) => {
            event.preventDefault();
            event.currentTarget.setPointerCapture(event.pointerId);
          }}
          onPointerMove={(event) => {
            const { currentTarget, pointerId, clientX } = event;
            const box = grid.current?.getBoundingClientRect();
            if (!box || !currentTarget.hasPointerCapture(pointerId)) return;
            change((100 * (clientX - box.left)) / box.width);
          }}
          onDoubleClick={() => setShare(50)}
          onKeyDown={(event) => {
            const step = { ArrowLeft: -5, ArrowRight: 5 }[event.key];
            if (!step) return;
            event.preventDefault();
            change(share + step);
          }}
          className="group flex cursor-col-resize touch-none justify-center outline-hidden"
        >
          <span className="h-full w-1 rounded-full bg-line group-hover:bg-line-strong group-focus-visible:w-1.5 group-focus-visible:bg-primary group-active:bg-primary" />
        </div>
      )}
      {right && (
        <div className="min-w-0" hidden={shown === "left"}>
          {right}
        </div>
      )}
    </div>
  );
}
