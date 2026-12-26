import { useEffect, useRef, useState } from "react";

const DAY_MS = 24 * 60 * 60 * 1000;
/**
 * Due dates and releases are the same for everybody. So that not all pages ask
 * at the same moment, each waits up to this long.
 */
export const SPREAD_MS = 8_000;

/** Renders again now and then, for texts like "in 5 minutes". */
export function useClock(everyMs = 20_000) {
  const [, render] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => render((count) => count + 1), everyMs);
    return () => clearInterval(timer);
  }, [everyMs]);
}

/**
 * Renders again when one of the dates passes while the page is open, and calls
 * `onPassed` some seconds later. A page that was open for more than a day
 * before is not worth a timer.
 */
export function useWhenPassed(
  dates: readonly (string | null | undefined)[],
  onPassed: () => void,
) {
  const [, render] = useState(0);
  const latest = useRef(onPassed);
  useEffect(() => {
    latest.current = onPassed;
  }, [onPassed]);

  const key = [...new Set(dates.filter(Boolean))].join(",");
  useEffect(() => {
    const timers = key
      .split(",")
      .map((date) => Date.parse(date) - Date.now())
      .filter((wait) => wait > 0 && wait < DAY_MS)
      .flatMap((wait) => [
        setTimeout(() => render((count) => count + 1), wait + 100),
        setTimeout(
          () => latest.current(),
          wait + 1_000 + Math.random() * SPREAD_MS,
        ),
      ]);
    return () => timers.forEach(clearTimeout);
  }, [key]);
}
