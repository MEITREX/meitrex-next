/**
 * Two-finger zoom on touch screens.
 *
 * The library zooms on Ctrl+wheel only, which is what a trackpad sends. Moving
 * both fingers pans; one finger is left to the browser's own scrolling.
 *
 * Ported from "note" by Niklas Krieger and Steffen Becker (MIT).
 */

interface Zoomable {
  getScale(): number;
  setScale(scale: number): void;
}

interface Fingers {
  x: number;
  y: number;
  distance: number;
}

/** Without a `scroller` the pinch only zooms. */
export function addPinch(
  host: HTMLElement,
  scroller: HTMLElement | undefined,
  viewer: Zoomable,
): void {
  /** The scale is measured from here, so that its limits cause no drift. */
  let start: (Fingers & { scale: number }) | undefined;
  let latest: Fingers | undefined;
  let frame = 0;

  const apply = () => {
    frame = 0;
    if (!start || !latest) return;
    if (scroller) {
      scroller.scrollLeft += start.x - latest.x;
      scroller.scrollTop += start.y - latest.y;
      const box = scroller.getBoundingClientRect();
      zoomAbout(viewer, latest.x - box.left, latest.y - box.top);
    }
    start.x = latest.x;
    start.y = latest.y;
    viewer.setScale(start.scale * (latest.distance / start.distance));
  };

  const down = (event: TouchEvent) => {
    const fingers = fingersOf(event);
    if (!fingers || fingers.distance < 1) return;
    if (event.cancelable) event.preventDefault();
    start = { ...fingers, scale: viewer.getScale() };
    latest = fingers;
  };
  const move = (event: TouchEvent) => {
    const fingers = fingersOf(event);
    if (!start || !fingers) return;
    if (event.cancelable) event.preventDefault();
    latest = fingers;
    frame ||= requestAnimationFrame(apply);
  };
  const up = (event: TouchEvent) => {
    if (!start || event.touches.length >= 2) return;
    if (frame) {
      cancelAnimationFrame(frame);
      apply();
    }
    start = latest = undefined;
  };

  // Not passive, otherwise the page scrolls under the fingers.
  host.addEventListener("touchstart", down, { passive: false });
  host.addEventListener("touchmove", move, { passive: false });
  host.addEventListener("touchend", up);
  host.addEventListener("touchcancel", up);
}

function fingersOf({ touches }: TouchEvent): Fingers | undefined {
  if (touches.length !== 2) return undefined;
  const [a, b] = [touches[0], touches[1]];
  return {
    x: (a.clientX + b.clientX) / 2,
    y: (a.clientY + b.clientY) / 2,
    distance: Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY),
  };
}

/**
 * Sets the point the next `setScale` keeps in place. There is no public way to
 * pass one, only the field that the library's own Ctrl+wheel handler uses. If an
 * update removes it, the pinch still works but zooms about the top of the view.
 */
function zoomAbout(viewer: Zoomable, x: number, y: number): void {
  const zoom = (viewer as { _zoom?: { pendingAnchor?: unknown } })._zoom;
  if (zoom && "pendingAnchor" in zoom) zoom.pendingAnchor = { x, y };
}
