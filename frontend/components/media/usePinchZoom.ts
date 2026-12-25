import { clamp } from "lodash-es";
import {
  type RefObject,
  useEffect,
  useEffectEvent,
  useLayoutEffect,
  useRef,
} from "react";

export const MIN_ZOOM = 1;
export const MAX_ZOOM = 4;

type Point = { x: number; y: number };

/**
 * Zoom with two fingers, or with ctrl and the mouse wheel. While the fingers
 * move, the content is only stretched; it is drawn again when they are lifted.
 */
export function usePinchZoom({
  viewport,
  content,
  zoom,
  setZoom,
}: {
  /** The box that scrolls. */
  viewport: HTMLElement | null;
  content: RefObject<HTMLElement | null>;
  zoom: number;
  setZoom: (zoom: number) => void;
}) {
  /** The place of the content that has to stay where it is on the screen. */
  const anchor = useRef<Point | null>(null);
  const lastZoom = useRef(zoom);

  // After every change of zoom, also by the buttons, the same place is shown.
  useLayoutEffect(() => {
    const box = viewport;
    const from = lastZoom.current;
    lastZoom.current = zoom;
    if (!box || from === zoom) return;
    const at = anchor.current ?? {
      x: box.clientWidth / 2,
      y: box.clientHeight / 2,
    };
    anchor.current = null;
    const factor = zoom / from;
    box.scrollTo({
      left: (box.scrollLeft + at.x) * factor - at.x,
      top: (box.scrollTop + at.y) * factor - at.y,
      behavior: "instant",
    });
  }, [viewport, zoom]);

  const finish = useEffectEvent((factor: number, at: Point) => {
    const next = clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
    if (next === zoom) return;
    anchor.current = at;
    setZoom(next);
  });
  const limit = useEffectEvent((factor: number) =>
    clamp(factor, MIN_ZOOM / zoom, MAX_ZOOM / zoom),
  );

  useEffect(() => {
    const box = viewport;
    if (!box) return;
    let pinch: { distance: number; at: Point; factor: number } | null = null;

    const measure = ([a, b]: TouchList) => {
      const { left, top } = box.getBoundingClientRect();
      return {
        distance: Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY),
        at: {
          x: (a.clientX + b.clientX) / 2 - left,
          y: (a.clientY + b.clientY) / 2 - top,
        },
      };
    };
    const handleTouchStart = (event: TouchEvent) => {
      if (event.touches.length !== 2) return;
      event.preventDefault();
      pinch = { ...measure(event.touches), factor: 1 };
    };
    const handleTouchMove = (event: TouchEvent) => {
      if (!pinch || event.touches.length !== 2) return;
      event.preventDefault();
      pinch.factor = limit(measure(event.touches).distance / pinch.distance);
      if (!content.current) return;
      const { style } = content.current;
      style.transformOrigin = `${box.scrollLeft + pinch.at.x}px ${box.scrollTop + pinch.at.y}px`;
      style.transform = `scale(${pinch.factor})`;
    };
    const handleTouchEnd = () => {
      if (!pinch) return;
      if (content.current) content.current.style.transform = "";
      finish(pinch.factor, pinch.at);
      pinch = null;
    };
    const handleWheel = (event: WheelEvent) => {
      if (!event.ctrlKey) return;
      event.preventDefault();
      const { left, top } = box.getBoundingClientRect();
      finish(Math.exp(-event.deltaY / 200), {
        x: event.clientX - left,
        y: event.clientY - top,
      });
    };

    // React's own listeners can't keep the browser from zooming the page.
    const options = { passive: false };
    box.addEventListener("touchstart", handleTouchStart, options);
    box.addEventListener("touchmove", handleTouchMove, options);
    box.addEventListener("touchend", handleTouchEnd);
    box.addEventListener("touchcancel", handleTouchEnd);
    box.addEventListener("wheel", handleWheel, options);
    return () => {
      box.removeEventListener("touchstart", handleTouchStart);
      box.removeEventListener("touchmove", handleTouchMove);
      box.removeEventListener("touchend", handleTouchEnd);
      box.removeEventListener("touchcancel", handleTouchEnd);
      box.removeEventListener("wheel", handleWheel);
    };
  }, [viewport, content]);
}
