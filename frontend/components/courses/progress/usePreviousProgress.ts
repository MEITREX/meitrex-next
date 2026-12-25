import { useEffect, useState } from "react";
import type { Area } from "./knowledgeAreas";

export type PreviousProgress = ReadonlyMap<string, number>;

/** The values of the last visit in this tab, to show what has changed. */
export function usePreviousProgress(
  courseId: string,
  areas: Area[],
): PreviousProgress {
  const storageKey = `progress:${courseId}`;
  const [previous] = useState(() => read(storageKey));

  useEffect(() => {
    const values = areas.flatMap((area) =>
      [area, ...area.skills].map(({ key, value }) => [key, value]),
    );
    try {
      sessionStorage.setItem(storageKey, JSON.stringify(values));
    } catch {
      // Without storage the page only can't show what has changed.
    }
  }, [areas, storageKey]);

  return previous;
}

function read(storageKey: string): PreviousProgress {
  try {
    return new Map(JSON.parse(sessionStorage.getItem(storageKey) ?? "[]"));
  } catch {
    return new Map();
  }
}
