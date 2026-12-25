import type { RecordSourceSelectorProxy } from "relay-runtime";

/** Shows a new content in its chapter without loading the course again. */
export function addContentToChapter(
  store: RecordSourceSelectorProxy,
  chapterId: string,
  contentId: string | undefined,
  /** A content in a stage is not one of the other contents. */
  { isInStage = false }: { isInStage?: boolean } = {},
) {
  const chapter = store.get(chapterId);
  const content = contentId ? store.get(contentId) : null;
  if (!chapter || !content) return;
  const fields = isInStage
    ? ["contents"]
    : ["contents", "contentsWithNoSection"];
  for (const field of fields) {
    const contents = chapter.getLinkedRecords(field);
    // a list that nobody has loaded yet must stay unknown
    if (contents) chapter.setLinkedRecords([...contents, content], field);
  }
}
