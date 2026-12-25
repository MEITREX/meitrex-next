import type { LecturerChapterFragment$data } from "@/__generated__/LecturerChapterFragment.graphql";
import { existing } from "@/components/courses/shared/existing";
import { orderBy } from "lodash-es";

export type Chapter = LecturerChapterFragment$data;
export type ChapterContent = Chapter["contents"][number];

/** A stage with the ids of its contents, as the server wants them back. */
export type StageInfo = {
  id: string;
  sectionId: string;
  /** "Introduction, stage 2" */
  name: string;
  number: number;
  required: string[];
  optional: string[];
};

/** All stages of a chapter in the order in which students see them. */
export function chapterStages(chapter: Chapter): StageInfo[] {
  return chapter.sections.flatMap((section) =>
    orderBy(section.stages, ({ position }) => position).map((stage, index) => ({
      id: stage.id,
      sectionId: section.id,
      name: `${section.name}, stage ${index + 1}`,
      number: index + 1,
      required: existing(stage.requiredContents).map(({ id }) => id),
      optional: existing(stage.optionalContents).map(({ id }) => id),
    })),
  );
}

/** Contents created by some dialogs arrive without a name at first. */
export const contentName = (content: ChapterContent) =>
  content.metadata?.name ?? "New content";

/** Swaps an item with its neighbour; null if there is none. */
export function moveItem<T>(items: readonly T[], item: T, by: -1 | 1) {
  const from = items.indexOf(item);
  const to = from + by;
  if (from < 0 || to < 0 || to >= items.length) return null;
  const moved = [...items];
  [moved[from], moved[to]] = [moved[to], moved[from]];
  return moved;
}
