import { DocxScrollViewer } from "@silurus/ooxml/docx";
import { drawing } from "./drawing";
import type { Opening } from "./opening";
import { PAGE_OPTIONS, pagedViewer } from "./pages";

export async function open(opening: Opening) {
  let update: (() => void) | undefined;
  const viewer = new DocxScrollViewer(opening.host, {
    ...opening.load,
    ...drawing,
    ...PAGE_OPTIONS,
    // Shows the first pages of a long document while the rest is laid out.
    progressiveLayout: true,
    onScaleChange: opening.onScale,
    onError: opening.onError,
    onVisiblePageChange: () => update?.(),
  });
  await viewer.load(opening.bytes);
  const paged = pagedViewer(opening, viewer, {
    count: () => viewer.pageCount,
    top: () => viewer.topVisiblePage,
    scrollTo: (index) => viewer.scrollToPage(index),
  });
  update = paged.update;
  return paged;
}
