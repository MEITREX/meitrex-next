import type { Opening, OpenViewer } from "./opening";
import { addPinch } from "./pinch";

/** For both viewers that show pages or slides below each other. */
export const PAGE_OPTIONS = {
  background: "var(--desk)",
  enableHyperlinks: false,
  enableTextSelection: true,
  enableZoom: true,
  refitOnResize: true,
};

/** What the library's viewers for pages and slides have in common. */
interface PageViewer {
  getScale(): number;
  setScale(scale: number): void;
  zoomIn(): void;
  zoomOut(): void;
  fitWidth(): void;
  readonly layoutComplete: boolean;
  waitUntilLayoutComplete(): Promise<void>;
}

interface Paging {
  count(): number;
  /** 0-based index of the first page in view. */
  top(): number;
  scrollTo(index: number): void;
}

/**
 * Position, pinch and keys for a scrolling viewer. Call `update` whenever the
 * viewer reports other visible pages.
 */
export function pagedViewer(
  { host, onPosition, onScale }: Opening,
  viewer: PageViewer,
  paging: Paging,
): OpenViewer & { update(): void } {
  const scroller = findScroller(host);
  scroller.tabIndex = 0;
  addPinch(host, scroller, viewer);

  /**
   * The page that was asked for, as long as nobody scrolls away from it. The
   * last pages often cannot get to the top of the view, and without this the
   * viewer would answer "page 9" to "go to page 10".
   */
  let asked: { page: number; at: number } | undefined;
  let last = "";
  let requests = 0;

  const currentPage = () => {
    if (asked && Math.abs(scroller.scrollTop - asked.at) > 2) asked = undefined;
    return asked?.page ?? pageInView(scroller, viewer) ?? paging.top() + 1;
  };

  const update = () => {
    const count = paging.count();
    const page = currentPage();
    const now = `${page}/${count}/${viewer.layoutComplete}`;
    if (now === last || count === 0) return;
    last = now;
    onPosition(page, count, viewer.layoutComplete);
  };

  const goTo = async (page: number) => {
    const request = ++requests;
    // The pages of a long document are laid out bit by bit.
    if (page > paging.count() && !viewer.layoutComplete)
      await viewer.waitUntilLayoutComplete();
    if (request !== requests || paging.count() === 0) return;
    const target = Math.min(Math.max(1, page), paging.count());
    paging.scrollTo(target - 1);
    asked = { page: target, at: scroller.scrollTop };
    update();
  };

  scroller.addEventListener("scroll", update, { passive: true });
  scroller.addEventListener("keydown", (event) => {
    if (event.ctrlKey || event.metaKey || event.altKey || event.shiftKey)
      return;
    const by =
      event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0;
    // Zoomed in, the arrows scroll sideways.
    if (!by || scroller.scrollWidth > scroller.clientWidth + 1) return;
    event.preventDefault();
    void goTo(currentPage() + by);
  });
  update();
  onScale(viewer.getScale());

  return {
    update,
    goTo: (page) => void goTo(page),
    zoom(to) {
      const page = currentPage();
      if (to === "in") viewer.zoomIn();
      else if (to === "out") viewer.zoomOut();
      else viewer.fitWidth();
      asked = { page, at: scroller.scrollTop };
    },
  };
}

function findScroller(host: HTMLElement): HTMLElement {
  for (const element of host.querySelectorAll<HTMLElement>("*")) {
    const { overflowX, overflowY } = getComputedStyle(element);
    if (/auto|scroll/.test(`${overflowX} ${overflowY}`)) return element;
  }
  return host;
}

/**
 * The page that is being read: the one under a line that is at the top of the
 * view when the document is at its start, and at the bottom at its end. So the
 * first and the last page have their turn even if several fit into the view.
 *
 * The library only tells the first visible page, so this reads the mounted ones
 * from a private field. Without it the first visible page is used.
 */
function pageInView(scroller: HTMLElement, viewer: object): number | undefined {
  const slots = (viewer as { _slots?: Map<number, { wrapper?: HTMLElement }> })
    ._slots;
  if (!(slots instanceof Map)) return undefined;
  const view = scroller.getBoundingClientRect();
  const range = scroller.scrollHeight - scroller.clientHeight;
  const line =
    view.top + (range > 0 ? scroller.scrollTop / range : 0) * view.height;
  let best: { page: number; distance: number } | undefined;
  for (const [index, { wrapper }] of slots) {
    const box = wrapper?.getBoundingClientRect();
    if (!box?.height) continue;
    const distance = Math.max(box.top - line, line - box.bottom, 0);
    if (!best || distance < best.distance) best = { page: index + 1, distance };
  }
  return best?.page;
}
