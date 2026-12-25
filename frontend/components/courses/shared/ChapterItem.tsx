import { ExpandMore } from "@mui/icons-material";
import { Collapse } from "@mui/material";
import { type ReactNode, useId } from "react";
import { chapterElementId } from "./useOpenChapters";

export function ChapterItems({ children }: { children: ReactNode }) {
  return (
    <div className="divide-y divide-line-strong rounded-card border border-line-strong">
      {children}
    </div>
  );
}

/** One foldable chapter in the list of a course. */
export function ChapterItem({
  id,
  title,
  status,
  indicator,
  menu,
  isOpen,
  onToggle,
  children,
}: {
  id: string;
  title: string;
  /** Line below the title: where the reader stands, or what is missing. */
  status: ReactNode;
  /** Progress ring or lock at the end of the row. */
  indicator?: ReactNode;
  /** Button beside the row, since buttons can't be nested. */
  menu?: ReactNode;
  isOpen: boolean;
  onToggle: () => void;
  children: ReactNode;
}) {
  const panelId = useId();
  return (
    <section data-focus-item id={chapterElementId(id)} className="scroll-mt-4">
      <div className="flex items-center rounded-card hover:bg-surface-hover">
        <h3 className="min-w-0 grow">
          <button
            type="button"
            aria-expanded={isOpen}
            aria-controls={isOpen ? panelId : undefined}
            onClick={onToggle}
            className="flex min-h-18 w-full cursor-pointer items-center gap-2.5 rounded-card px-3 py-3 text-left sm:gap-3.5 sm:px-5"
          >
            <ExpandMore
              className={`flex-none text-fg-muted transition-transform ${isOpen ? "rotate-180" : ""}`}
            />
            <span className="flex min-w-0 grow flex-col gap-0.5">
              <span className="text-[17px]/6 font-medium wrap-anywhere sm:text-[19px]/6">
                {title}
              </span>
              <span className="text-sm/5 text-fg-muted">{status}</span>
            </span>
            {indicator}
          </button>
        </h3>
        {menu && <div className="flex-none pr-3 sm:pr-5">{menu}</div>}
      </div>
      <Collapse in={isOpen} mountOnEnter unmountOnExit>
        <div
          id={panelId}
          className="flex flex-col gap-5 px-3 pt-1 pb-5 sm:max-wide:px-5 wide:pr-5 wide:pl-14"
        >
          {children}
        </div>
      </Collapse>
    </section>
  );
}

/** A named group of stages in a chapter. */
export function ChapterSection({
  title,
  menu,
  children,
}: {
  title: ReactNode;
  menu?: ReactNode;
  children: ReactNode;
}) {
  return (
    // without a menu it is no section that can be deleted
    <div
      data-focus-item={menu ? "" : undefined}
      className="flex flex-col gap-3"
    >
      <div className="flex items-center justify-between gap-2">
        <h4 className="min-w-0 text-base font-medium wrap-anywhere">{title}</h4>
        {menu}
      </div>
      {children}
    </div>
  );
}
