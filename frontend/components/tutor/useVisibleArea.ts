import { useSyncExternalStore } from "react";

function subscribe(listener: () => void) {
  const viewport = window.visualViewport;
  viewport?.addEventListener("resize", listener);
  viewport?.addEventListener("scroll", listener);
  return () => {
    viewport?.removeEventListener("resize", listener);
    viewport?.removeEventListener("scroll", listener);
  };
}

/** As text, because a new object each time would render without end. */
function read() {
  const viewport = window.visualViewport;
  // While somebody has zoomed in, the visible area says nothing about keyboards.
  return viewport && viewport.scale < 1.05
    ? `${Math.round(viewport.offsetTop)} ${Math.round(viewport.height)}`
    : "";
}

/** The part of the page above the on-screen keyboard; null if not known. */
export function useVisibleArea() {
  const area = useSyncExternalStore(subscribe, read, () => "");
  if (!area) return null;
  const [top, height] = area.split(" ").map(Number);
  return { top, height };
}
