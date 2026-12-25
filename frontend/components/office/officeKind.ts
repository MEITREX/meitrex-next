import type { OfficeKind } from "./frame/protocol";

export type { OfficeKind };

const KIND_BY_TYPE: Record<string, OfficeKind> = {
  "application/vnd.openxmlformats-officedocument.wordprocessingml.document":
    "docx",
  "application/vnd.openxmlformats-officedocument.presentationml.presentation":
    "pptx",
  "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": "xlsx",
};

/**
 * Which Office format the viewer can draw this file as, or null for none.
 *
 * The content type counts first and the name second, because uploads often
 * arrive as "application/octet-stream". Old binary formats (.doc, .ppt, .xls)
 * and files with macros are not supported.
 */
export function officeKind(
  name?: string | null,
  contentType?: string | null,
): OfficeKind | null {
  const type = contentType?.split(";", 1)[0].trim().toLowerCase() ?? "";
  if (Object.hasOwn(KIND_BY_TYPE, type)) return KIND_BY_TYPE[type];
  // Another specific type wins over the ending of the name.
  if (
    type &&
    type !== "application/octet-stream" &&
    type !== "binary/octet-stream" &&
    type !== "application/zip" &&
    type !== "application/x-zip-compressed"
  )
    return null;
  const ending = /\.(docx|pptx|xlsx)$/i.exec(name?.trim() ?? "")?.[1];
  return (ending?.toLowerCase() as OfficeKind | undefined) ?? null;
}

/**
 * The slide that a page of the PDF version shows.
 *
 * MEITREX makes the PDF with LibreOffice, which leaves hidden slides out, and
 * the AI and saved positions count the pages of that PDF. `hiddenSlides` has the
 * 1-based numbers from the viewer's `onLoad`.
 */
export function slideOfPdfPage(
  pdfPage: number,
  hiddenSlides: readonly number[],
): number {
  let slide = pdfPage;
  for (const hidden of [...hiddenSlides].sort((a, b) => a - b))
    if (hidden <= slide) slide++;
  return slide;
}

/** The other direction: null for a hidden slide, which has no page. */
export function pdfPageOfSlide(
  slide: number,
  hiddenSlides: readonly number[],
): number | null {
  if (hiddenSlides.includes(slide)) return null;
  return slide - hiddenSlides.filter((hidden) => hidden < slide).length;
}
