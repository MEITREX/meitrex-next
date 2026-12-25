import { XlsxViewer, XlsxWorkbook } from "@silurus/ooxml/xlsx";
import { drawing } from "./drawing";
import type { Opening, OpenViewer } from "./opening";
import { addPinch } from "./pinch";

/** Sheets are counted as Excel shows them: hidden ones are left out. */
export async function open(opening: Opening): Promise<OpenViewer> {
  const workbook = await XlsxWorkbook.load(opening.bytes, {
    ...opening.load,
    ...drawing,
  });
  const all = Array.from({ length: workbook.sheetCount }, (_, index) => index);
  const visible = all.filter((index) => !workbook.isHidden(index));
  const sheets = visible.length > 0 ? visible : all;
  const report = (index: number) =>
    opening.onPosition(
      Math.max(1, sheets.indexOf(index) + 1),
      sheets.length,
      true,
    );

  const viewer = XlsxViewer.fromWorkbook(opening.host, workbook, {
    enableHyperlinks: false,
    showZoomSlider: false,
    hiddenSheetMode: visible.length > 0 ? "skip" : "show",
    onScaleChange: opening.onScale,
    onError: opening.onError,
    onSheetChange: report,
  });
  await viewer.goToSheet(sheets[0]);
  addPinch(opening.host, undefined, viewer);
  report(viewer.sheetIndex);
  opening.onScale(viewer.getScale());

  return {
    goTo(page) {
      const sheet = sheets[Math.min(Math.max(1, page), sheets.length) - 1];
      if (sheet !== viewer.sheetIndex)
        viewer.goToSheet(sheet).catch(opening.onError);
    },
    zoom(to) {
      if (to === "in") viewer.zoomIn();
      else if (to === "out") viewer.zoomOut();
      else viewer.fitWidth();
    },
  };
}
