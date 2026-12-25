import type { RecordProxy, RecordSourceSelectorProxy } from "relay-runtime";

/** Lists of a chapter and of its stages in which a content can appear. */
const CHAPTER_LISTS = ["contents", "contentsWithNoSection"];
const STAGE_LISTS = ["requiredContents", "optionalContents"];

/** Takes a deleted content out of the lists of the course page. */
export function removeContentFromChapter(
  store: RecordSourceSelectorProxy,
  chapterId: string,
  contentId: string,
) {
  const chapter = store.get(chapterId);
  if (!chapter) return;

  function removeFrom(record: RecordProxy, lists: string[]) {
    for (const list of lists) {
      const contents = record.getLinkedRecords(list);
      if (!contents) continue;
      record.setLinkedRecords(
        contents.filter((content) => content?.getDataID() !== contentId),
        list,
      );
    }
  }
  removeFrom(chapter, CHAPTER_LISTS);
  for (const section of chapter.getLinkedRecords("sections") ?? []) {
    for (const stage of section?.getLinkedRecords("stages") ?? []) {
      if (stage) removeFrom(stage, STAGE_LISTS);
    }
  }
}
