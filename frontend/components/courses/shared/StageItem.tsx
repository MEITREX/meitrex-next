import { CheckRounded, LockOutlined } from "@mui/icons-material";
import type { ReactNode } from "react";

export type StageStatus = "done" | "started" | "open" | "locked";

const circles: Record<StageStatus, string> = {
  done: "bg-success text-on-success",
  started: "border-2 border-line-control bg-surface",
  open: "border-2 border-line-control bg-surface",
  locked: "bg-surface-muted text-fg-muted",
};

export function StageItems({ children }: { children: ReactNode }) {
  return <ol>{children}</ol>;
}

/** One stage on the line that leads through a section. */
export function StageItem({
  number,
  note,
  status = "open",
  menu,
  children,
}: {
  number: number;
  /** Follows the name: "done", "finish stage 1 first". */
  note?: string;
  status?: StageStatus;
  menu?: ReactNode;
  children: ReactNode;
}) {
  return (
    <li data-focus-item className="group flex gap-2.5 sm:gap-4">
      <div className="relative w-7 flex-none">
        <span
          aria-hidden
          className={`absolute top-7 bottom-0 left-3 border-l-4 group-last:hidden ${
            status === "done"
              ? "border-success-light"
              : "border-dotted border-line-strong"
          }`}
        />
        <span
          aria-hidden
          className={`relative flex size-7 items-center justify-center rounded-full text-sm font-bold ${circles[status]}`}
        >
          {status === "done" ? (
            <CheckRounded sx={{ fontSize: 18 }} />
          ) : status === "locked" ? (
            <LockOutlined sx={{ fontSize: 16 }} />
          ) : (
            number
          )}
        </span>
      </div>
      <div className="flex min-w-0 grow flex-col gap-2.5 pb-5 group-last:pb-0">
        <div className="flex min-h-7 items-center justify-between gap-2">
          <h5 className="text-sm font-medium">
            Stage {number}
            {note && (
              <span className="font-normal text-fg-muted">, {note}</span>
            )}
          </h5>
          {menu && <div className="-my-2 flex-none">{menu}</div>}
        </div>
        {children}
      </div>
    </li>
  );
}

/** Contents side by side where there is room, otherwise below each other. */
export function ContentGrid({ children }: { children: ReactNode }) {
  return (
    <div className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,300px),1fr))] gap-3">
      {children}
    </div>
  );
}
