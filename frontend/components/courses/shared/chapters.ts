import { orderBy } from "lodash-es";
import { formatDay, isPast } from "./dates";

type Chapter = {
  readonly startDate: string;
  readonly suggestedStartDate?: string | null;
  readonly suggestedEndDate?: string | null;
  readonly userProgress: {
    readonly completedContents: number;
    readonly totalContents: number;
  };
};

export type ChapterStatus =
  "locked" | "empty" | "done" | "behind" | "current" | "open";

/** The number decides; lecturers change it when they move a chapter. */
export function sortChapters<
  T extends { readonly number: number; readonly startDate: string },
>(chapters: readonly T[]): T[] {
  return orderBy(chapters, [
    (chapter) => chapter.number,
    (chapter) => new Date(chapter.startDate).getTime(),
  ]);
}

/** "2. Software Architecture", unless the title already has a number. */
export function numberedTitle(index: number, title: string) {
  return /^(\d|(chapter|kapitel|week|unit)\b)/i.test(title)
    ? title
    : `${index + 1}. ${title}`;
}

/** Where a student stands in a chapter. */
export function chapterStatus(chapter: Chapter): ChapterStatus {
  const { completedContents, totalContents } = chapter.userProgress;
  if (!isPast(chapter.startDate)) return "locked";
  if (totalContents === 0) return "empty";
  if (completedContents >= totalContents) return "done";
  if (chapter.suggestedEndDate && isPast(chapter.suggestedEndDate)) {
    return "behind";
  }
  return chapter.suggestedStartDate && isPast(chapter.suggestedStartDate)
    ? "current"
    : "open";
}

export function chapterStatusText(chapter: Chapter) {
  const { startDate, suggestedStartDate, suggestedEndDate } = chapter;
  switch (chapterStatus(chapter)) {
    case "locked":
      return `Locked until ${formatDay(startDate)}`;
    case "empty":
      return "No contents yet";
    case "done":
      return "Done";
    case "behind":
      return `Catch up, planned until ${formatDay(suggestedEndDate!)}`;
    case "current":
      return suggestedEndDate
        ? `Current chapter, planned until ${formatDay(suggestedEndDate)}`
        : "Current chapter";
    case "open":
      return suggestedStartDate
        ? `Open, planned from ${formatDay(suggestedStartDate)}`
        : "Open";
  }
}
