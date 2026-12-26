import { useLayoutEffect, useRef } from "react";
import { useLocation, useNavigationType } from "react-router";

/** How long a page may take to load before its old position is given up. */
const RESTORE_TIMEOUT = 3000;

/** Anybody can write a link that ends in "#%", which cannot be decoded. */
function anchorOf(hash: string) {
  try {
    return decodeURIComponent(hash.slice(1));
  } catch {
    return "";
  }
}

/**
 * The page scrolls inside the sheet and not in the window, so the browser
 * can't do this itself: a new page starts at the top, "back" returns to where
 * the page was left, and a change of only the query keeps the position.
 *
 * Returns the ref for the sheet.
 */
export function useSheetScroll() {
  const sheet = useRef<HTMLDivElement>(null);
  const { key, pathname, hash } = useLocation();
  const isBackOrForward = useNavigationType() === "POP";
  const positions = useRef(new Map<string, number>());
  const lastPathname = useRef(pathname);

  // Remember the position while scrolling: when the page changes, the old
  // content is already gone.
  useLayoutEffect(() => {
    const element = sheet.current;
    if (!element) return;
    const remember = () => positions.current.set(key, element.scrollTop);
    element.addEventListener("scroll", remember, { passive: true });
    return () => element.removeEventListener("scroll", remember);
  }, [key]);

  useLayoutEffect(() => {
    const element = sheet.current;
    const isNewPage = lastPathname.current !== pathname;
    lastPathname.current = pathname;
    if (!element) return;

    const target = isBackOrForward ? (positions.current.get(key) ?? 0) : 0;
    const anchor = anchorOf(hash);
    if (!anchor && !isNewPage) return;

    /** Returns whether the position could be reached. */
    const scroll = () => {
      if (anchor && !target) {
        const goal = document.getElementById(anchor);
        goal?.scrollIntoView();
        return goal !== null;
      }
      element.scrollTop = target;
      return Math.abs(element.scrollTop - target) < 2;
    };
    if (scroll()) return;

    // The content is still loading; try again whenever it grows.
    const observer = new MutationObserver(() => {
      if (scroll()) stop();
    });
    const stop = () => {
      observer.disconnect();
      clearTimeout(timeout);
      for (const type of ["wheel", "touchstart", "keydown"])
        element.removeEventListener(type, stop);
    };
    const timeout = setTimeout(stop, RESTORE_TIMEOUT);
    for (const type of ["wheel", "touchstart", "keydown"])
      element.addEventListener(type, stop, { passive: true });
    observer.observe(element, { childList: true, subtree: true });
    return stop;
  }, [key, pathname, hash, isBackOrForward]);

  return sheet;
}
