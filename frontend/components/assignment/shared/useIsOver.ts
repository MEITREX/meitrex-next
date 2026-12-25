import { useEffect, useState } from "react";

/** setTimeout can't wait longer than this. */
const LONGEST_WAIT_MS = 2 ** 31 - 1;

/** Whether a deadline has passed; changes while the page is open. */
export function useIsOver(endDate: string) {
  const end = new Date(endDate).getTime();
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    if (end <= now) return;
    const timer = setTimeout(
      () => setNow(Date.now()),
      Math.min(Math.max(end - Date.now(), 0) + 500, LONGEST_WAIT_MS),
    );
    return () => clearTimeout(timer);
  }, [end, now]);

  return end <= now;
}
