import { EmptyState } from "@/components/ui/EmptyState";
import {
  Add,
  ChevronLeft,
  ChevronRight,
  Download,
  ErrorOutlined,
  FitScreen,
  Remove,
  VisibilityOffOutlined,
} from "@mui/icons-material";
import { Button, IconButton, LinearProgress } from "@mui/material";
import clsx from "clsx";
import { useEffect, useEffectEvent, useRef, useState } from "react";
import type { OfficeKind } from "./officeKind";
import { openSession, type Failure, type Session } from "./session";

export interface OfficeViewerProps {
  /** Where the file can be fetched, for example a presigned URL. */
  url: string;
  name: string;
  kind: OfficeKind;
  /** 1-based page, slide or visible sheet. Changing it scrolls there. */
  page?: number;
  onPageChange?: (page: number) => void;
  /**
   * Called once the file is drawn. `hiddenSlides` has the 1-based numbers of
   * hidden slides, for `slideOfPdfPage`.
   */
  onLoad?: (info: { hiddenSlides: number[] }) => void;
  /** Must give the viewer a height. */
  className?: string;
}

const UNIT: Record<OfficeKind, string> = {
  docx: "Page",
  pptx: "Slide",
  xlsx: "Sheet",
};

const FAILURES: Record<Failure, { text: string; retry?: boolean }> = {
  unavailable: {
    text: "The viewer could not be loaded. Check your connection.",
    retry: true,
  },
  network: {
    text: "The file could not be loaded. If trying again does not help, reload the page.",
    retry: true,
  },
  timeout: {
    text: "It takes too long to open. Large files can be too much for this device.",
    retry: true,
  },
  "too-large": { text: "Files of more than 100 MB are not shown here." },
  limit: { text: "It contains too much data to be shown here." },
  password: { text: "It is protected with a password." },
  legacy: {
    text: "It is in an old Office format. Only .docx, .pptx and .xlsx can be shown.",
  },
  "not-office": { text: "It is not a valid Office file." },
  unreadable: { text: "It is damaged or contains something unknown." },
};

/**
 * Draws a Word, PowerPoint or Excel file without converting it. The file is
 * parsed and drawn in a sandboxed frame, see docs/design/office-viewer.md.
 */
export function OfficeViewer({
  url,
  name,
  kind,
  page,
  onPageChange,
  onLoad,
  className = "h-[80dvh] min-h-96",
}: OfficeViewerProps) {
  const container = useRef<HTMLDivElement>(null);
  const session = useRef<Session>(null);
  /**
   * The pages the frame has told, up to the last one that came back as `page`.
   * They may come back late, when the frame is further already, and must not
   * scroll it back.
   */
  const reported = useRef<number[]>([]);
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<ViewerState>(LOADING);
  const { status, position } = state;

  const change = (next: Partial<ViewerState>) =>
    setState((current) => ({ ...current, ...next }));

  // The file stays open for many renders, so these must not be the callbacks of
  // the render that opened it.
  const tellPage = useEffectEvent((next: number) => onPageChange?.(next));
  const tellLoaded = useEffectEvent((hiddenSlides: number[]) =>
    onLoad?.({ hiddenSlides }),
  );

  const open = useEffectEvent((element: HTMLElement) => {
    setState(LOADING);
    reported.current = [];
    return openSession({
      container: element,
      url,
      name,
      kind,
      page: page ?? 1,
      onProgress: (progress) => change({ progress }),
      onOpened(hidden) {
        change({ status: "open", hidden });
        tellLoaded(hidden);
      },
      onPosition(current, count, complete) {
        change({ position: { page: current, count, complete } });
        if (current === reported.current.at(-1)) return;
        reported.current.push(current);
        tellPage(current);
      },
      onScale: (scale) => change({ scale }),
      onIncomplete: () => change({ incomplete: true }),
      onFailed: (failure) => change({ status: failure }),
    });
  });

  const file = withoutSignature(url);
  useEffect(() => {
    if (!container.current) return;
    const current = open(container.current);
    session.current = current;
    return () => {
      session.current = null;
      current.close();
    };
  }, [file, kind, attempt]);

  useEffect(() => {
    if (!page) return;
    const index = reported.current.lastIndexOf(page);
    if (index === -1) session.current?.goTo(page);
    else reported.current.splice(0, index);
  }, [page]);

  const isOpen = status === "open";
  const failure = isOpen || status === "loading" ? undefined : FAILURES[status];
  const download = (
    <Button
      variant={failure?.retry ? "outlined" : "contained"}
      startIcon={<Download />}
      href={url}
      download={name}
      rel="noreferrer"
    >
      Download
    </Button>
  );

  return (
    <section
      aria-label={name}
      className={clsx(
        "flex min-w-0 flex-col overflow-hidden rounded-box border border-line",
        className,
      )}
    >
      {!failure && (
        <div
          role="toolbar"
          aria-label="Page and zoom"
          className="flex shrink-0 items-center gap-1 border-b border-line bg-surface px-1 text-sm text-fg-muted"
        >
          <IconButton
            aria-label={`Previous ${UNIT[kind].toLowerCase()}`}
            disabled={!isOpen || !position || position.page <= 1}
            onClick={() => position && session.current?.goTo(position.page - 1)}
          >
            <ChevronLeft />
          </IconButton>
          <span aria-live="polite" className="min-w-0 truncate tabular-nums">
            {isOpen && position ? positionText(kind, position) : UNIT[kind]}
          </span>
          {isOpen && position && state.hidden.includes(position.page) && (
            <VisibilityOffOutlined
              fontSize="small"
              titleAccess="Hidden in the presentation"
            />
          )}
          <IconButton
            aria-label={`Next ${UNIT[kind].toLowerCase()}`}
            disabled={!isOpen || !position || position.page >= position.count}
            onClick={() => position && session.current?.goTo(position.page + 1)}
          >
            <ChevronRight />
          </IconButton>
          <span className="flex-1" />
          <IconButton
            aria-label="Zoom out"
            disabled={!isOpen}
            onClick={() => session.current?.zoom("out")}
          >
            <Remove />
          </IconButton>
          <span className="w-11 text-center tabular-nums max-sm:hidden">
            {isOpen && `${Math.round(state.scale * 100)}%`}
          </span>
          <IconButton
            aria-label="Zoom in"
            disabled={!isOpen}
            onClick={() => session.current?.zoom("in")}
          >
            <Add />
          </IconButton>
          <IconButton
            aria-label="Fit to width"
            disabled={!isOpen}
            onClick={() => session.current?.zoom("width")}
          >
            <FitScreen />
          </IconButton>
        </div>
      )}
      {isOpen && state.incomplete && (
        <p
          role="status"
          className="shrink-0 bg-warning-soft px-3 py-2 text-sm text-fg"
        >
          Some parts of this file could not be drawn.{" "}
          <a href={url} download={name} className="text-primary underline">
            Download it
          </a>{" "}
          to see everything.
        </p>
      )}
      {failure ? (
        <div role="alert" className="overflow-y-auto p-3">
          <EmptyState
            title="This file can't be shown here"
            icon={<ErrorOutlined />}
            action={
              <div className="flex flex-wrap justify-center gap-2">
                {failure.retry && (
                  <Button
                    variant="contained"
                    onClick={() => setAttempt(attempt + 1)}
                  >
                    Try again
                  </Button>
                )}
                {download}
              </div>
            }
          >
            {failure.text}
          </EmptyState>
        </div>
      ) : null}
      {/* Stays mounted after a failure, for the next attempt. */}
      <div
        className={clsx(
          "relative min-h-0 flex-1 bg-canvas",
          failure && "hidden",
        )}
      >
        <div ref={container} className="absolute inset-0" />
        {status === "loading" && (
          <div
            role="status"
            className="absolute inset-0 flex flex-col items-center justify-center gap-3 px-6 text-fg-muted"
          >
            <LinearProgress
              aria-label="Loading file"
              variant={
                state.progress && state.progress < 1
                  ? "determinate"
                  : "indeterminate"
              }
              value={(state.progress ?? 0) * 100}
              sx={{ width: "100%", maxWidth: 240 }}
            />
            {state.progress === 1 ? "Opening file" : "Loading file"}
          </div>
        )}
      </div>
    </section>
  );
}

interface ViewerState {
  status: "loading" | "open" | Failure;
  progress?: number;
  position?: { page: number; count: number; complete: boolean };
  hidden: number[];
  scale: number;
  incomplete: boolean;
}

const LOADING: ViewerState = {
  status: "loading",
  hidden: [],
  scale: 1,
  incomplete: false,
};

function positionText(
  kind: OfficeKind,
  { page, count, complete }: NonNullable<ViewerState["position"]>,
) {
  // The pages of a long document are counted while it is already readable.
  const total = complete ? `${count}` : `${count}+`;
  return `${UNIT[kind]} ${page} of ${total}`;
}

/** A presigned URL changes with every query, though the file stays the same. */
function withoutSignature(url: string) {
  const parsed = new URL(url, window.location.href);
  for (const name of [...parsed.searchParams.keys()])
    if (/^x-amz-/i.test(name)) parsed.searchParams.delete(name);
  return parsed.href;
}
