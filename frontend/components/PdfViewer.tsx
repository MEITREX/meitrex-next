import { ErrorState } from "@/components/ui/ErrorState";
import { LoadingState } from "@/components/ui/LoadingState";
import {
  Add,
  ChevronLeft,
  ChevronRight,
  FitScreenOutlined,
  Remove,
} from "@mui/icons-material";
import { IconButton, Tooltip } from "@mui/material";
import { clamp, range } from "lodash-es";
import {
  type KeyboardEvent,
  type ReactNode,
  useEffect,
  useRef,
  useState,
} from "react";
import { ErrorBoundary } from "react-error-boundary";
import { Document, Page, pdfjs } from "react-pdf";
import "react-pdf/dist/Page/AnnotationLayer.css";
import "react-pdf/dist/Page/TextLayer.css";
import {
  useDebounceValue,
  useIntersectionObserver,
  useResizeObserver,
} from "usehooks-ts";
import { MAX_ZOOM, MIN_ZOOM, usePinchZoom } from "./media/usePinchZoom";

pdfjs.GlobalWorkerOptions.workerSrc = new URL(
  "pdfjs-dist/build/pdf.worker.min.mjs",
  import.meta.url,
).toString();

/** Phones refuse to draw much larger pictures. */
const MAX_CANVAS_PIXELS = 16_000_000;
const THUMBNAIL_WIDTH = 88;

/**
 * Shows a PDF page by page, with a bar for page and zoom and small pictures of
 * all pages below. It keeps the page itself, or takes `page` from outside.
 */
export function PdfViewer({
  url,
  page: givenPage,
  onPageChange,
  onProgressChange,
  onRetry,
  thumbnails,
}: {
  url: string;
  /** 1-based. */
  page?: number;
  onPageChange?: (page: number) => void;
  /** Gets the share of pages that were open for some seconds. */
  onProgressChange?: (fraction: number) => void;
  /** Called to get a new address after an error. */
  onRetry?: () => void;
  /** Ready-made pictures by page, so that they need not be drawn here. */
  thumbnails?: ReadonlyMap<number, string>;
}) {
  const [ownPage, setOwnPage] = useState(1);
  const [pageCount, setPageCount] = useState(0);
  const [attempt, setAttempt] = useState(0);
  const [isDamaged, setDamaged] = useState(false);
  const page = clamp(givenPage ?? ownPage, 1, pageCount || Infinity);

  function goTo(target: number) {
    const next = clamp(Math.round(target), 1, pageCount || 1);
    setOwnPage(next);
    if (next !== page) onPageChange?.(next);
  }

  useViewedPages(page, pageCount, onProgressChange);

  const [zoom, setZoom] = useState(1);
  const root = useRef<HTMLDivElement>(null!);
  // Exists only once the document is loaded, so an effect has to wait for it.
  const [viewport, setViewport] = useState<HTMLDivElement | null>(null);
  const content = useRef<HTMLDivElement>(null);
  const { width = 0 } = useResizeObserver({ ref: root, box: "content-box" });
  // While hidden behind a tab the width is 0; then the last one is kept.
  const [fitWidth, setFitWidth] = useDebounceValue(0, 150);
  useEffect(() => {
    if (width > 0) setFitWidth(Math.floor(width));
  }, [width, setFitWidth]);
  usePinchZoom({ viewport, content, zoom, setZoom });

  function handleKeyDown(event: KeyboardEvent) {
    const isInField = (event.target as HTMLElement).closest("input, a");
    if (isInField || event.altKey || event.ctrlKey || event.metaKey) return;
    // A zoomed page moves with the arrow keys instead.
    if (zoom > 1 && event.target === viewport) return;
    if (event.key === "ArrowLeft" || event.key === "PageUp") goTo(page - 1);
    else if (event.key === "ArrowRight" || event.key === "PageDown") {
      goTo(page + 1);
    } else return;
    event.preventDefault();
  }

  const [ratio, setRatio] = useState(Math.SQRT2);
  const pageWidth = Math.round(fitWidth * zoom);

  const error = (
    <ErrorState
      title="The document could not be loaded"
      message={
        isDamaged
          ? "The file is damaged or not a PDF."
          : "Check your connection, or download the file."
      }
      onRetry={() => {
        setAttempt((count) => count + 1);
        setDamaged(false);
        onRetry?.();
      }}
    />
  );

  return (
    <div
      ref={root}
      onKeyDown={handleKeyDown}
      className="w-full min-w-0 overflow-hidden rounded-box border border-line-strong bg-surface-muted"
    >
      <PdfToolbar
        page={page}
        pageCount={pageCount}
        goTo={goTo}
        zoom={zoom}
        setZoom={setZoom}
      />
      {/* A fault while drawing must not take the page around it away. */}
      <ErrorBoundary key={attempt} fallback={error}>
        <Document
          file={url}
          suspense={false}
          onLoadSuccess={({ numPages }) => setPageCount(numPages)}
          onItemClick={({ pageNumber }) => goTo(pageNumber)}
          externalLinkTarget="_blank"
          externalLinkRel="noopener noreferrer"
          loading={<LoadingState label="Loading document" />}
          onLoadError={({ name }) => setDamaged(name === "InvalidPDFException")}
          error={error}
        >
          <div
            ref={setViewport}
            tabIndex={zoom > 1 ? 0 : undefined}
            role={zoom > 1 ? "region" : undefined}
            aria-label={zoom > 1 ? `Page ${page}, zoomed in` : undefined}
            // Zoomed in, the box keeps its size and the page moves inside.
            style={{ height: fitWidth ? fitWidth * ratio : undefined }}
            className="overflow-auto"
          >
            <div ref={content} className="w-fit origin-top-left">
              {fitWidth > 0 && pageCount > 0 && (
                <Page
                  suspense={false}
                  pageNumber={page}
                  width={pageWidth}
                  devicePixelRatio={Math.min(
                    window.devicePixelRatio,
                    Math.sqrt(MAX_CANVAS_PIXELS / (pageWidth ** 2 * ratio)),
                  )}
                  onLoadSuccess={({ originalWidth, originalHeight }) =>
                    setRatio(originalHeight / originalWidth)
                  }
                  loading={
                    <div style={{ width: pageWidth }}>
                      <LoadingState label="Loading page" />
                    </div>
                  }
                  error={
                    <p className="p-6" style={{ width: pageWidth }}>
                      This page could not be shown.
                    </p>
                  }
                />
              )}
            </div>
          </div>
          {pageCount > 1 && (
            <Thumbnails
              page={page}
              pageCount={pageCount}
              ratio={ratio}
              pictures={thumbnails}
              goTo={goTo}
            />
          )}
        </Document>
      </ErrorBoundary>
    </div>
  );
}

/** Reports the share of pages that were open for at least five seconds. */
function useViewedPages(
  page: number,
  pageCount: number,
  onProgressChange?: (fraction: number) => void,
) {
  const viewed = useRef(new Set<number>());
  useEffect(() => {
    if (!pageCount || !onProgressChange) return;
    const timeout = setTimeout(() => {
      viewed.current.add(page);
      onProgressChange(viewed.current.size / pageCount);
    }, 5_000);
    return () => clearTimeout(timeout);
  }, [page, pageCount, onProgressChange]);
}

function PdfToolbar({
  page,
  pageCount,
  goTo,
  zoom,
  setZoom,
}: {
  page: number;
  pageCount: number;
  goTo: (page: number) => void;
  zoom: number;
  setZoom: (zoom: number) => void;
}) {
  /** What is being typed; null while the field shows the open page. */
  const [typed, setTyped] = useState<string | null>(null);

  function finishTyping() {
    if (typed && Number(typed) > 0) goTo(Number(typed));
    setTyped(null);
  }

  return (
    <div
      role="toolbar"
      aria-label="Page and zoom"
      className="flex items-center justify-between gap-1 border-b border-line-strong bg-surface px-1"
    >
      <div className="flex items-center">
        <ToolButton
          label="Previous page"
          disabled={page <= 1}
          onClick={() => goTo(page - 1)}
        >
          <ChevronLeft />
        </ToolButton>
        <input
          aria-label="Page"
          inputMode="numeric"
          value={typed ?? String(page)}
          onChange={(event) =>
            setTyped(event.target.value.replace(/\D/g, "").slice(0, 5))
          }
          onFocus={(event) => event.target.select()}
          onBlur={finishTyping}
          onKeyDown={(event) => {
            if (event.key === "Enter") finishTyping();
          }}
          className="h-8 w-12 rounded-control border border-line-strong bg-surface text-center max-wide:h-10 max-wide:text-base"
        />
        <span className="px-1.5 text-sm whitespace-nowrap text-fg-muted">
          of {pageCount || "…"}
        </span>
        <ToolButton
          label="Next page"
          disabled={page >= pageCount}
          onClick={() => goTo(page + 1)}
        >
          <ChevronRight />
        </ToolButton>
      </div>
      <div className="flex items-center">
        <ToolButton
          label="Zoom out"
          disabled={zoom <= MIN_ZOOM}
          onClick={() => setZoom(Math.max(MIN_ZOOM, zoom / 1.25))}
        >
          <Remove />
        </ToolButton>
        <span className="w-11 text-center text-sm text-fg-muted max-sm:hidden">
          {Math.round(zoom * 100)}%
        </span>
        <ToolButton
          label="Zoom in"
          disabled={zoom >= MAX_ZOOM}
          onClick={() => setZoom(Math.min(MAX_ZOOM, zoom * 1.25))}
        >
          <Add />
        </ToolButton>
        <ToolButton
          label="Fit to width"
          disabled={zoom === 1}
          onClick={() => setZoom(1)}
        >
          <FitScreenOutlined />
        </ToolButton>
      </div>
    </div>
  );
}

function ToolButton({
  label,
  disabled,
  onClick,
  children,
}: {
  label: string;
  disabled: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <Tooltip title={label}>
      {/* A disabled button gives no events for the tooltip. */}
      <span>
        <IconButton aria-label={label} disabled={disabled} onClick={onClick}>
          {children}
        </IconButton>
      </span>
    </Tooltip>
  );
}

function Thumbnails({
  page,
  pageCount,
  ratio,
  pictures,
  goTo,
}: {
  page: number;
  pageCount: number;
  ratio: number;
  pictures?: ReadonlyMap<number, string>;
  goTo: (page: number) => void;
}) {
  const strip = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const current = strip.current?.children[page - 1] as HTMLElement | null;
    if (!strip.current || !current) return;
    strip.current.scrollTo({
      left:
        current.offsetLeft -
        (strip.current.clientWidth - current.clientWidth) / 2,
    });
  }, [page]);

  return (
    <div
      ref={strip}
      className="relative flex gap-2.5 overflow-x-auto border-t border-line-strong bg-surface p-2.5"
    >
      {range(1, pageCount + 1).map((number) => (
        <button
          key={number}
          type="button"
          aria-label={`Page ${number}`}
          aria-current={number === page ? "page" : undefined}
          onClick={() => goTo(number)}
          className={`flex-none rounded-sm bg-white text-xs text-fg-muted ${
            number === page
              ? "outline-3 outline-offset-1 outline-primary"
              : "outline-1 outline-line-strong hover:outline-primary"
          }`}
        >
          <Thumbnail
            number={number}
            height={THUMBNAIL_WIDTH * ratio}
            picture={pictures?.get(number)}
          />
        </button>
      ))}
    </div>
  );
}

/** Draws the page only when it is about to be seen. */
function Thumbnail({
  number,
  height,
  picture,
}: {
  number: number;
  height: number;
  picture?: string;
}) {
  const { ref, isIntersecting } = useIntersectionObserver({
    rootMargin: "200px",
    freezeOnceVisible: true,
  });
  const size = { width: THUMBNAIL_WIDTH, height };

  return (
    <span ref={ref} className="block overflow-hidden" style={size}>
      {picture ? (
        <img
          src={picture}
          alt=""
          loading="lazy"
          className="size-full object-contain"
        />
      ) : (
        isIntersecting && (
          <Page
            suspense={false}
            pageNumber={number}
            width={THUMBNAIL_WIDTH}
            renderTextLayer={false}
            renderAnnotationLayer={false}
            loading={null}
            error={null}
          />
        )
      )}
    </span>
  );
}
