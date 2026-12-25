import { useSearchParams } from "@/src/navigation";
import { useEffect, useState } from "react";

export const chapterElementId = (id: string) => `chapter-${id}`;

/**
 * Which chapters of a list are unfolded. Links with `?chapterId=`, for example
 * from the search, unfold that chapter and scroll to it.
 */
export function useOpenChapters(initial: string | undefined) {
  const linked = useSearchParams().get("chapterId");
  const [openIds, setOpenIds] = useState<ReadonlySet<string>>(
    () => new Set([linked ?? initial].filter((id) => id !== undefined)),
  );

  const [lastLinked, setLastLinked] = useState(linked);
  if (linked !== lastLinked) {
    setLastLinked(linked);
    if (linked) setOpenIds(new Set(openIds).add(linked));
  }

  useEffect(() => {
    if (!linked) return;
    document
      .getElementById(chapterElementId(linked))
      ?.scrollIntoView({ behavior: "smooth" });
  }, [linked]);

  function toggle(id: string) {
    const next = new Set(openIds);
    if (!next.delete(id)) next.add(id);
    setOpenIds(next);
  }

  return { openIds, setOpenIds, toggle };
}
