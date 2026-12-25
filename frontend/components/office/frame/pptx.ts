import { PptxPresentation, PptxScrollViewer } from "@silurus/ooxml/pptx";
import { drawing } from "./drawing";
import type { Opening } from "./opening";
import { PAGE_OPTIONS, pagedViewer } from "./pages";

export async function open(opening: Opening) {
  const presentation = await PptxPresentation.load(opening.bytes, {
    ...opening.load,
    ...drawing,
  });
  let update: (() => void) | undefined;
  const viewer = PptxScrollViewer.fromPresentation(opening.host, presentation, {
    ...PAGE_OPTIONS,
    enableMediaPlayback: false,
    onScaleChange: opening.onScale,
    onError: opening.onError,
    onVisibleSlideChange: () => update?.(),
  });
  const paged = pagedViewer(opening, viewer, {
    count: () => viewer.slideCount,
    top: () => viewer.topVisibleSlide,
    scrollTo: (index) => viewer.scrollToSlide(index),
  });
  update = paged.update;

  await presentation.waitUntilLayoutComplete();
  const hidden: number[] = [];
  for (let index = 0; index < presentation.slideCount; index++)
    if (presentation.isHidden(index)) hidden.push(index + 1);
  return { ...paged, hidden };
}
