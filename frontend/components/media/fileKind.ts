import { officeKind } from "@/components/office/officeKind";

export type FileInfo = {
  readonly name: string;
  readonly type: string;
  readonly contentType?: string | null;
  readonly downloadUrl: string;
  readonly attachmentUrl?: string | null;
  readonly standardizedDownloadUrl?: string | null;
};

export type FileKind = "player" | "document" | "image" | "other" | "missing";

/** Other pictures, such as SVG, are only served as a download. */
const SHOWN_IMAGES = /^image\/(png|jpeg|gif|webp|avif|bmp)$/;

export const isPlayable = ({ type }: { readonly type: string }) =>
  type === "VIDEO" || type === "AUDIO";

/** How a file is shown. The type of the uploaded file counts, then the name. */
export function fileKind(file: FileInfo): FileKind {
  const { type, contentType } = file;
  if (!file.downloadUrl) return "missing";
  if (isPlayable(file)) return "player";
  if (contentType?.startsWith("image/") || type === "IMAGE") {
    return !contentType || SHOWN_IMAGES.test(contentType) ? "image" : "other";
  }
  return pdfUrl(file) || officeKind(file.name, contentType)
    ? "document"
    : "other";
}

/** The file itself if it is a PDF, or the PDF version made by the server. */
export function pdfUrl({
  name,
  contentType,
  downloadUrl,
  standardizedDownloadUrl,
}: FileInfo): string | null {
  if (standardizedDownloadUrl) return standardizedDownloadUrl;
  const isPdf = contentType
    ? contentType.startsWith("application/pdf")
    : /\.pdf$/i.test(name.trim());
  return isPdf && downloadUrl ? downloadUrl : null;
}
